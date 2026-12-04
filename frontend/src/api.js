const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL || '').replace(/\/+$/, '');
const REQUEST_TIMEOUT_MS = 12000;

export class ApiError extends Error {
  constructor(message, status = null) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
  }
}

function encodeCredentials({ username, password }) {
  const bytes = new TextEncoder().encode(`${username}:${password}`);
  let binary = '';
  bytes.forEach((byte) => { binary += String.fromCharCode(byte); });
  return `Basic ${btoa(binary)}`;
}

function getErrorMessage(status, payload) {
  if (payload && typeof payload.message === 'string') return payload.message;
  const messages = {
    400: 'The request could not be understood. Check the submitted information.',
    401: 'Email or password is incorrect. Please try again.',
    403: 'Your account does not have permission to access this resource.',
    404: 'The requested information could not be found.',
    409: 'The request cannot be completed right now. Check your account status or license availability.',
    500: 'The service encountered an error. Please try again later.',
  };
  return messages[status] || payload?.error || `The request failed (${status}).`;
}

export async function apiRequest(path, credentials, options = {}) {
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS);
  const headers = new Headers(options.headers || {});
  headers.set('Authorization', encodeCredentials(credentials));
  if (options.body && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }

  try {
    const response = await fetch(`${API_BASE_URL}${path}`, {
      ...options,
      headers,
      signal: controller.signal,
    });
    const responseText = await response.text();
    let payload = null;
    if (responseText) {
      try {
        payload = JSON.parse(responseText);
      } catch {
        payload = null;
      }
    }

    if (!response.ok) {
      throw new ApiError(getErrorMessage(response.status, payload), response.status);
    }
    return payload;
  } catch (error) {
    if (error instanceof ApiError) throw error;
    if (error.name === 'AbortError') {
      throw new ApiError('The service took too long to respond. Please try again.');
    }
    throw new ApiError('Unable to connect to RP-Cloud Labs. Check your connection and try again.');
  } finally {
    clearTimeout(timeout);
  }
}

export function getProfile(credentials) {
  return apiRequest('/students/me', credentials);
}

export function getTools(credentials) {
  return apiRequest('/tools', credentials);
}

export function getSessions(credentials) {
  return apiRequest('/sessions', credentials);
}

export function createSession(credentials, tool) {
  return apiRequest('/sessions', credentials, {
    method: 'POST',
    body: JSON.stringify({ tool }),
  });
}
