const API_BASE_URL = (process.env.EXPO_PUBLIC_API_BASE_URL || 'http://10.0.2.2:8080').replace(/\/+$/, '');

export class ApiError extends Error {
  constructor(message, status) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
  }
}

function sendMultipartRequest(url, { method = 'POST', body, headers, timeoutMs }) {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    xhr.open(method, url, true);
    if (timeoutMs) xhr.timeout = timeoutMs;
    Object.entries(headers).forEach(([name, value]) => xhr.setRequestHeader(name, value));

    xhr.onload = () => resolve({
      ok: xhr.status >= 200 && xhr.status < 300,
      status: xhr.status,
      headers: { get: (name) => xhr.getResponseHeader(name) },
      json: async () => JSON.parse(xhr.responseText),
    });
    xhr.onerror = () => reject(new TypeError('Network request failed'));
    xhr.ontimeout = () => reject(new Error('Request timed out'));
    xhr.onabort = () => reject(new Error('Request was aborted'));
    xhr.send(body);
  });
}

export async function apiRequest(path, { token, binary = false, ...options } = {}) {
  const headers = { Accept: 'application/json', ...options.headers };
  const isFormData = typeof FormData !== 'undefined' && options.body instanceof FormData;
  if (options.body != null && !isFormData) {
    headers['Content-Type'] = 'application/json';
  }
  if (token) headers.Authorization = `Bearer ${token}`;

  let response;
  try {
    response = isFormData
      ? await sendMultipartRequest(`${API_BASE_URL}${path}`, { ...options, headers })
      : await fetch(`${API_BASE_URL}${path}`, { ...options, headers });
  } catch (cause) {
    const method = (options.method || 'GET').toUpperCase();
    const reason = cause?.message ? ` (${cause.message})` : '';
    console.warn(`Agroassist API request failed: ${method} ${path}`, cause);
    throw new ApiError(
      `Cannot reach Agroassist at ${API_BASE_URL} for ${method} ${path}${reason}. Check that the backend is running and the mobile API URL is correct.`,
      0,
    );
  }

  const contentType = response.headers.get('content-type') || '';
  const payload = contentType.includes('json') ? await response.json().catch(() => null) : null;
  if (!response.ok) {
    const message = payload?.detail || payload?.message || payload?.title || `Request failed (${response.status})`;
    throw new ApiError(message, response.status);
  }
  if (binary) {
    if (!contentType.startsWith('audio/wav')) throw new ApiError('Invalid audio response', 502);
    return new Uint8Array(await response.arrayBuffer());
  }
  return payload;
}
