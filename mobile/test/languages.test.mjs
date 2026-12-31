import assert from 'node:assert/strict';
import test from 'node:test';
import { languageCode, messages, translate } from '../src/i18n/messages.mjs';

test('old sessions use English and unknown messages are left intact', () => {
  assert.equal(languageCode(undefined), 'en');
  assert.equal(languageCode('other'), 'en');
  assert.equal(translate('en', 'Ask'), 'Ask');
  assert.equal(translate('mr', 'Untranslated error'), 'Untranslated error');
  assert.equal(translate('hi', 'constructor'), 'constructor');
});

test('every localized message has both regional versions', () => {
  for (const [key, pair] of Object.entries(messages)) {
    assert.equal(pair.length, 2, key);
    for (const language of ['hi', 'mr']) assert.match(translate(language, key), /[\u0900-\u097f]/u, key);
  }
  assert.equal(translate('mr', 'Ask'), 'विचारा');
  assert.equal(translate('hi', 'Ask'), 'पूछें');
});

test('weather tips preserve the farmer’s crop and stage', () => {
  const tip = 'No major weather-related action is indicated for भात at flowering by this forecast. Continue checking local field conditions.';
  assert.match(translate('mr', tip), /^भात at flowering · अंदाज/);
  assert.equal(translate('en', tip), tip);
});
