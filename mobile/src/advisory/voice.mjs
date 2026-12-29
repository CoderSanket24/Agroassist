export const DEFAULT_ENGLISH = 'en-US';

// An empty list can also mean the recognizer does not expose its installed models.
// In that case let the on-device recognizer try English and report its own error.
export function englishLocale(installed = []) {
  const tags = installed.map((tag) => tag.replaceAll('_', '-'));
  return tags.find((tag) => /^en-US$/i.test(tag))
    || tags.find((tag) => /^en(-|$)/i.test(tag))
    || DEFAULT_ENGLISH;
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

  function read(text, onFinish, onFailure) {
    const chunks = splitForSpeech(text, speech.maxSpeechInputLength || 3000);
    const run = {};
    active = run;
    const finish = (callback) => {
      if (active !== run) return;
      active = null;
      callback();
    };
    const next = (index) => {
      if (active !== run) return;
      if (index === chunks.length) return finish(onFinish);
      try {
        speech.speak(chunks[index], {
          language: DEFAULT_ENGLISH,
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
