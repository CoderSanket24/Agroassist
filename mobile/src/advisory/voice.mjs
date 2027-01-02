export const DEFAULT_ENGLISH = 'en-US';

const FARM_TERMS = {
  en: ['wheat', 'rice', 'cotton', 'sugarcane', 'soybean', 'sowing', 'irrigation', 'kharif', 'rabi'],
  hi: ['गेहूँ', 'धान', 'कपास', 'गन्ना', 'सोयाबीन', 'बुवाई', 'सिंचाई', 'खरीफ', 'रबी'],
  mr: ['गहू', 'भात', 'कापूस', 'ऊस', 'सोयाबीन', 'पेरणी', 'सिंचन', 'खरीप', 'रब्बी'],
};

// Hints are local to the device. Never replace a recognized word or number in the farmer's draft.
export function speechHints(language, context) {
  const farm = [context.crop, context.growthStage, context.season, context.district]
    .map(value => value?.trim()).filter(value => value && value.length <= 40 && !/\p{N}/u.test(value));
  return [...new Set([...farm, ...(FARM_TERMS[language] ?? FARM_TERMS.en)])];
}

// An empty list can also mean the recognizer does not expose its installed models.
// In that case let the on-device recognizer try the selected language and report its own error.
export function englishLocale(installed = []) {
  const tags = installed.map((tag) => tag.replaceAll('_', '-'));
  return tags.find((tag) => /^en-US$/i.test(tag))
    || tags.find((tag) => /^en(-|$)/i.test(tag))
    || DEFAULT_ENGLISH;
}

export function speechLocale(language, installed = []) {
  if (language !== 'hi' && language !== 'mr') return englishLocale(installed);
  const preferred = language + '-IN';
  const tags = installed.map(tag => tag.replaceAll('_', '-'));
  return tags.find(tag => tag.toLowerCase() === preferred.toLowerCase())
    || tags.find(tag => tag.toLowerCase().split('-')[0] === language)
    || preferred;
}

// Android reports both a missing language pack and an unsupported language as
// "language-not-supported". Only code 13 has a downloadable pack.
export function recognitionAction({ error, code }, platform) {
  if (error === 'not-allowed' || (platform === 'android' && code === 9)) return 'settings';
  if (error === 'language-not-supported' && platform === 'android' && code === 13) return 'download';
  if (error === 'language-not-supported' || error === 'service-not-allowed') return 'server';
  return 'retry';
}

export async function microphoneAccess(audio, appState, run) {
  const permission = await audio.getRecordingPermissionsAsync();
  if (run.cancelled || appState.currentState !== 'active') return 'cancelled';
  // Android can briefly background the app even when permission was already granted.
  if (permission.granted) return 'granted';
  if (permission.canAskAgain === false) return 'denied';

  run.requestingPermission = true;
  try {
    const result = await audio.requestRecordingPermissionsAsync();
    if (run.cancelled) return 'cancelled';
    if (!result.granted) return 'denied';
    return appState.currentState === 'active' ? 'granted' : 'retry';
  } finally {
    run.requestingPermission = false;
  }
}

export function appendTranscript(original, transcript) {
  return [original.trim(), transcript.trim()].filter(Boolean).join(' ').slice(0, 2000);
}

export function splitForSpeech(text, limit) {
  const chunks = [];
  let remaining = text.trim();
  while (remaining.length > limit) {
    let end = remaining.lastIndexOf(' ', limit);
    if (end < 1) {
      end = limit;
      // Keep a surrogate pair together when breaking a long word.
      if (end > 1 && /[\uD800-\uDBFF]/.test(remaining[end - 1])) end--;
    }
    chunks.push(remaining.slice(0, end));
    remaining = remaining.slice(end).trimStart();
  }
  if (remaining) chunks.push(remaining);
  return chunks;
}

export function createAnswerReader(speech) {
  let active = null;

  async function stop() {
    active = null;
    await speech.stop().catch(() => {});
  }

  async function read(text, onFinish, onFailure, language = 'en') {
    const chunks = splitForSpeech(text, speech.maxSpeechInputLength || 3000);
    const run = {};
    active = run;
    const finish = (callback) => {
      if (active !== run) return;
      active = null;
      callback();
    };
    let locale = speechLocale(language);
    if (speech.getAvailableVoicesAsync) {
      // Some engines otherwise silently play regional answers with an English voice.
      let voices;
      try {
        voices = await speech.getAvailableVoicesAsync();
      } catch {
        voices = [];
      }
      if (active !== run) return;
      const tags = (voices || []).map(voice => voice.language).filter(Boolean);
      locale = speechLocale(language, tags);
      if ((language !== 'en' || tags.length) && !tags.some(tag => tag.replaceAll('_', '-') === locale)) return finish(onFailure);
    }
    const next = (index) => {
      if (active !== run) return;
      if (index === chunks.length) return finish(onFinish);
      try {
        speech.speak(chunks[index], {
          language: locale,
          rate: 0.94,
          onDone: () => next(index + 1),
          onStopped: () => finish(onFinish),
          onError: () => finish(onFailure),
        });
      } catch {
        finish(onFailure);
      }
    };
    next(0);
  }

  return { read, stop };
}
