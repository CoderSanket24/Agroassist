import * as SecureStore from 'expo-secure-store';

const SESSION_KEY = 'agroassist.session.v1';

export async function loadSession() {
  const storedValue = await SecureStore.getItemAsync(SESSION_KEY);
  if (!storedValue) return null;
  try {
    const session = JSON.parse(storedValue);
    return typeof session?.accessToken === 'string' ? session : null;
  } catch {
    await SecureStore.deleteItemAsync(SESSION_KEY);
    return null;
  }
}

export async function saveSession(session) {
  await SecureStore.setItemAsync(SESSION_KEY, JSON.stringify(session));
}

export async function clearSession() {
  await SecureStore.deleteItemAsync(SESSION_KEY);
}
