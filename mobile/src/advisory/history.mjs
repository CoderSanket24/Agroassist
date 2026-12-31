const LIMIT = 10;
const FIELDS = ['crop', 'growthStage', 'season', 'district'];

function validEntry(entry) {
  const { response, question, context, savedAt } = entry ?? {};
  return typeof question === 'string' && question.trim() && Number.isFinite(savedAt)
    && context && FIELDS.every(field => context[field] == null || typeof context[field] === 'string')
    && typeof response?.answer === 'string' && typeof response.advisoryId === 'string'
    && typeof response.whyThisAdvice === 'string' && Array.isArray(response.citations)
    && response.citations.every(citation => typeof citation?.title === 'string');
}

// One encrypted record per account. The store outlives an Ask tab mount, including pending requests.
export function createAdvisoryHistory(storage, farmerId) {
  if (!farmerId) throw new Error('A farmer ID is required for Ask history.');
  const key = 'agroassist.ask.v1.' + farmerId;
  const options = { keychainAccessible: storage.WHEN_UNLOCKED_THIS_DEVICE_ONLY };
  const listeners = new Set();
  let state = { entries: [], warning: '' };
  let pending;

  function publish(entries, warning = '') {
    state = { entries, warning };
    listeners.forEach(listener => listener());
  }

  function load() {
    if (!pending) {
      pending = storage.getItemAsync(key, options).then(value => {
        if (!value) return;
        const entries = JSON.parse(value);
        publish(entries.filter(validEntry).slice(0, LIMIT));
      }).catch(() => publish([], 'Could not load recent questions on this phone.'));
    }
    return pending;
  }

  function add(question, context, response) {
    const entry = { question, context, response, savedAt: Date.now() };
    pending = load().then(async () => {
      const others = state.entries.filter(item => item.question !== question
        || (item.response.language || 'en') !== (response.language || 'en')
        || FIELDS.some(field => item.context[field] !== context[field]));
      const entries = [entry, ...others].slice(0, LIMIT);
      try {
        await storage.setItemAsync(key, JSON.stringify(entries), options);
        publish(entries);
      } catch {
        publish(entries, 'Could not save recent questions. New answers may disappear after a reload.');
      }
    });
    return pending;
  }

  function clear() {
    pending = load().then(async () => {
      try {
        await storage.deleteItemAsync(key, options);
        publish([]);
      } catch {
        publish(state.entries, 'Could not clear recent questions. Please try again.');
      }
    });
    return pending;
  }

  return {
    load, add, clear,
    snapshot: () => state,
    subscribe(listener) {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
  };
}
