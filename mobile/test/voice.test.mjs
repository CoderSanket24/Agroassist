import assert from 'node:assert/strict';
import test from 'node:test';
import { appendTranscript, createAnswerReader, englishLocale, microphoneAccess, recognitionAction, speechHints, speechLocale, splitForSpeech } from '../src/advisory/voice.mjs';
import { plainText } from '../src/advisory/plainText.mjs';

test('speech hints use the selected language and avoid biasing numbers or rewriting a transcript', () => {
  const hints = speechHints('hi', { crop: ' गेहूँ ', district: 'नागपुर', season: 'रबी', growthStage: '२० दिन' });
  assert.deepEqual(hints.slice(0, 3), ['गेहूँ', 'रबी', 'नागपुर']);
  assert.equal(hints.filter(term => term === 'गेहूँ').length, 1);
  assert.ok(!hints.includes('२० दिन'));
  assert.ok(speechHints('mr', {}).includes('पेरणी'));
  assert.ok(speechHints('en', {}).includes('sowing'));
  assert.equal(appendTranscript('', 'गेहूं १२ दिन'), 'गेहूं १२ दिन');
});

test('starting local recording reuses the permission already granted to Speak', async () => {
  const audio = {
    getRecordingPermissionsAsync: async () => ({ granted: true }),
    requestRecordingPermissionsAsync: assert.fail,
  };
  assert.equal(await microphoneAccess(audio, { currentState: 'active' }, {}), 'granted');
  assert.equal(await microphoneAccess(audio, { currentState: 'background' }, {}), 'cancelled');
});

test('permission prompt may briefly hide the app before recording starts', async () => {
  const run = {};
  const app = { currentState: 'active' };
  const audio = {
    getRecordingPermissionsAsync: async () => ({ granted: false, canAskAgain: true }),
    requestRecordingPermissionsAsync: async () => {
      app.currentState = 'background';
      assert.equal(run.requestingPermission, true);
      app.currentState = 'active';
      return { granted: true };
    },
  };
  assert.equal(await microphoneAccess(audio, app, run), 'granted');
  assert.equal(run.requestingPermission, false);
});

test('microphone access respects denial, leaving the screen and an inactive app', async () => {
  const app = { currentState: 'active' };
  const run = {};
  const audio = {
    getRecordingPermissionsAsync: async () => ({ granted: false, canAskAgain: false }),
    requestRecordingPermissionsAsync: assert.fail,
  };
  assert.equal(await microphoneAccess(audio, app, run), 'denied');
  audio.getRecordingPermissionsAsync = async () => ({ granted: false, canAskAgain: true });
  audio.requestRecordingPermissionsAsync = async () => ({ granted: false });
  assert.equal(await microphoneAccess(audio, app, run), 'denied');
  audio.requestRecordingPermissionsAsync = async () => {
    app.currentState = 'background';
    return { granted: true };
  };
  assert.equal(await microphoneAccess(audio, app, run), 'retry');
  assert.equal(run.requestingPermission, false);
  app.currentState = 'active';
  audio.requestRecordingPermissionsAsync = async () => {
    run.cancelled = true;
    return { granted: true };
  };
  assert.equal(await microphoneAccess(audio, app, run), 'cancelled');
});

test('removes bold formatting from spoken and displayed advice without changing the content', () => {
  assert.equal(plainText('- **Seedlings:** Spots\n- **Leaves:** Rings'), '- Seedlings: Spots\n- Leaves: Rings');
  assert.equal(plainText('3 * 4 = 12'), '3 * 4 = 12');
});

test('uses an installed English dialect and prefers US English when available', () => {
  assert.equal(englishLocale(['hi-IN', 'en_IN']), 'en-IN');
  assert.equal(englishLocale(['en-GB', 'en-US']), 'en-US');
  assert.equal(englishLocale(['hi-IN']), 'en-US');
  assert.equal(englishLocale([]), 'en-US');
});

test('interim and final transcripts use the original typed question as their base', () => {
  const base = 'My rice ';
  assert.equal(appendTranscript(base, 'has'), 'My rice has');
  assert.equal(appendTranscript(base, ' has spots. '), 'My rice has spots.');
  assert.equal(appendTranscript('', 'x'.repeat(2100)).length, 2000);
});

test('splits a long response at whitespace and respects native limits for long tokens', () => {
  assert.deepEqual(splitForSpeech('rice leaf spots', 9), ['rice leaf', 'spots']);
  assert.deepEqual(splitForSpeech('abcd🌱efgh', 5), ['abcd', '🌱efg', 'h']);
});

test('plays one English chunk at a time and completes once', () => {
  const calls = [];
  const reader = createAnswerReader({
    maxSpeechInputLength: 5,
    speak: (text, options) => calls.push({ text, options }),
  });
  let finished = 0;
  reader.read('rice spots', () => finished++, assert.fail);
  assert.equal(calls.length, 1);
  assert.equal(calls[0].options.language, 'en-US');
  calls[0].options.onDone();
  assert.deepEqual(calls.map((c) => c.text), ['rice', 'spots']);
  calls[1].options.onDone();
  assert.equal(finished, 1);
});

test('late callbacks cannot resume playback or interrupt the next answer after Stop', async () => {
  const calls = [];
  const reader = createAnswerReader({
    maxSpeechInputLength: 5,
    speak: (_, options) => calls.push(options),
    stop: async () => {},
  });
  reader.read('rice spots', assert.fail, assert.fail);
  await reader.stop();
  let failed = false;
  reader.read('next', assert.fail, () => { failed = true; });
  calls[0].onDone();
  calls[0].onStopped();
  assert.equal(calls.length, 2);
  calls[1].onError();
  assert.ok(failed);
});

test('Hindi and Marathi use their own offline locales even with English installed', () => {
  assert.equal(speechLocale('hi', ['en-US', 'hi_IN']), 'hi-IN');
  assert.equal(speechLocale('mr', ['en-US']), 'mr-IN');
  assert.equal(speechLocale('mr', ['mr', 'mr-IN']), 'mr-IN');
});

test('reader uses the answer language and reports a missing regional voice', async () => {
  const calls = [];
  const reader = createAnswerReader({
    getAvailableVoicesAsync: async () => [{ language: 'mr_IN' }, { language: 'en-IN' }],
    speak: (_, options) => calls.push(options.language),
  });
  await reader.read('मराठी', assert.fail, assert.fail, 'mr');
  await reader.read('हिन्दी', assert.fail, () => calls.push('unavailable'), 'hi');
  assert.deepEqual(calls, ['mr-IN', 'unavailable']);
});

test('a stopped voice lookup cannot start reading an old answer', async () => {
  const reader = createAnswerReader({
    getAvailableVoicesAsync: async () => [],
    stop: async () => {},
    speak: assert.fail,
  });
  const pending = reader.read('मराठी', assert.fail, assert.fail, 'mr');
  await reader.stop();
  await pending;
});

test('recognition failures offer the right alternative without recording automatically', () => {
  const android = (code, error = 'language-not-supported') => recognitionAction({ code, error }, 'android');
  assert.equal(android(13), 'download');
  assert.equal(android(12), 'server');
  assert.equal(android(9, 'service-not-allowed'), 'settings');
  assert.equal(android(6, 'speech-timeout'), 'retry');
  assert.equal(recognitionAction({ error: 'language-not-supported' }, 'ios'), 'server');
});

test('an empty voice list offers regional playback fallback instead of guessing a voice', async () => {
  const reader = createAnswerReader({ getAvailableVoicesAsync: async () => [], speak: assert.fail });
  let failed = false;
  await reader.read('भात', assert.fail, () => { failed = true; }, 'mr');
  assert.equal(failed, true);
});
