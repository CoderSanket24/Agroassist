import assert from 'node:assert/strict';
import test from 'node:test';
import { createAdvisoryHistory } from '../src/advisory/history.mjs';
import { spokenAnswer } from '../src/advisory/plainText.mjs';

function memoryStorage() {
  const data = new Map();
  return {
    data,
    async getItemAsync(key) { return data.get(key) ?? null; },
    async setItemAsync(key, value) { data.set(key, value); },
    async deleteItemAsync(key) { data.delete(key); },
  };
}

function response(id) {
  return {
    advisoryId: String(id), answer: 'Check the soil.', whyThisAdvice: 'See the guide.',
    confidence: { score: 0.77, level: 'high' }, needsMoreContext: false,
    citations: [{ sourceId: 'soil-guide', title: 'Guide', page: 2, url: 'https://example.org/guide' }],
  };
}

test('reopens a question, farm context and cited answer after reload for the same farmer only', async () => {
  const storage = memoryStorage();
  const first = createAdvisoryHistory(storage, 'farmer-1');
  const context = { crop: 'Rice', district: 'Raigad' };
  await first.add('When should I test?', context, response(1));
  const reloaded = createAdvisoryHistory(storage, 'farmer-1');
  await reloaded.load();
  const [entry] = reloaded.snapshot().entries;
  assert.equal(entry.question, 'When should I test?');
  assert.deepEqual(entry.context, context);
  assert.deepEqual(entry.response, response(1));
  assert.ok(Number.isFinite(entry.savedAt));
  const second = createAdvisoryHistory(storage, 'farmer-2');
  await second.load();
  assert.deepEqual(second.snapshot().entries, []);
  await second.add('Another question', {}, response(2));
  await second.clear();
  assert.equal(storage.data.size, 1);
  assert.deepEqual(second.snapshot().entries, []);
  assert.throws(() => createAdvisoryHistory(storage, undefined));
});

test('an uncited answer keeps its spoken warning after a reload without altering older answers', async () => {
  const storage = memoryStorage();
  const saved = { ...response(2), language: 'hi', generalAi: true, confidence: null,
    citations: [], whyThisAdvice: 'यह सामान्य जवाब गलत हो सकता है।', answer: 'स्थानीय मौसम देखें।' };
  await createAdvisoryHistory(storage, 'farmer-1').add('गेहूँ कब बोएं?', {}, saved);
  const reopened = createAdvisoryHistory(storage, 'farmer-1');
  await reopened.load();
  const [{ response: answer }] = reopened.snapshot().entries;
  assert.deepEqual(answer, saved);
  assert.equal(spokenAnswer(answer), saved.whyThisAdvice + ' ' + saved.answer);
  assert.equal(spokenAnswer(response(1)), response(1).answer);
});

test('keeps the newest ten, promotes repeats, and distinguishes different farm contexts', async () => {
  const history = createAdvisoryHistory(memoryStorage(), 'farmer-1');
  await history.load();
  for (let i = 0; i < 12; i++) await history.add('Question ' + i, {}, response(i));
  await history.add('Question 9', { crop: 'Corn' }, response(12));
  await history.add('Question 9', {}, response(13));
  const { entries } = history.snapshot();
  assert.equal(entries.length, 10);
  assert.deepEqual(entries.slice(0, 3).map(entry => entry.response.advisoryId), ['13', '12', '11']);
  assert.equal(entries.at(-1).question, 'Question 3');
});

test('rapid saves and clears are ordered and results are visible after returning to Ask', async () => {
  const storage = memoryStorage();
  const history = createAdvisoryHistory(storage, 'farmer-1');
  const calls = [];
  const stop = history.subscribe(() => calls.push(history.snapshot().entries.length));
  await Promise.all([history.load(), history.add('First', {}, response(1)), history.clear()]);
  stop();
  await history.add('Second', {}, response(2));
  assert.equal(calls.at(-1), 0);
  const reloaded = createAdvisoryHistory(storage, 'farmer-1');
  await reloaded.load();
  assert.deepEqual(reloaded.snapshot().entries.map(item => item.question), ['Second']);
});

test('an unreadable cache or failed write leaves the live answer usable', async () => {
  const storage = memoryStorage();
  storage.getItemAsync = async () => '{';
  storage.setItemAsync = async () => { throw new Error('storage full'); };
  const history = createAdvisoryHistory(storage, 'farmer-1');
  await history.load();
  assert.ok(history.snapshot().warning);
  await history.add('Question', {}, response(1));
  assert.equal(history.snapshot().entries[0].response.answer, 'Check the soil.');
  assert.ok(history.snapshot().warning);
  await history.clear();
  assert.equal(history.snapshot().warning, '');
});

test('the same question in different answer languages survives reload and old entries default to English', async () => {
  const storage = memoryStorage();
  const history = createAdvisoryHistory(storage, 'farmer-1');
  await history.add('When?', {}, response(1));
  await history.add('When?', {}, { ...response(2), language: 'hi' });
  await history.add('When?', {}, { ...response(3), language: 'mr' });
  await history.add('When?', {}, { ...response(4), language: 'en' });
  const reopened = createAdvisoryHistory(storage, 'farmer-1');
  await reopened.load();
  assert.deepEqual(reopened.snapshot().entries.map(item => item.response.language), ['en', 'mr', 'hi']);
});
