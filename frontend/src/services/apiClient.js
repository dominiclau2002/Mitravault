import { BASE_URL, REQUEST_TIMEOUT_MS } from '../config/env';

let unauthorizedHandler = null;
let tokenProvider = () => {
  try {
    return JSON.parse(localStorage.getItem('crm_auth') || '{}')?.token || null;
  } catch {
    return null;
  }
};

export const configureApiClient = ({ onUnauthorized, getToken } = {}) => {
  if (onUnauthorized) {
    unauthorizedHandler = onUnauthorized;
  }

  if (getToken) {
    tokenProvider = getToken;
  }
};

export const createServiceError = (message, status = 500, details = null) => ({
  message,
  status,
  details,
});

const parseResponse = async (response) => {
  if (response.status === 204) {
    return null;
  }

  const contentType = response.headers.get('content-type') || '';

  if (contentType.includes('application/json')) {
    return response.json();
  }

  const text = await response.text();
  return text || null;
};

export const apiRequest = async (path, options = {}) => {
  const {
    method = 'GET',
    body,
    headers = {},
    timeoutMs = REQUEST_TIMEOUT_MS,
    skipAuth = false,
  } = options;

  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), timeoutMs);

  const token = skipAuth ? null : tokenProvider?.();
  const requestHeaders = {
    Accept: 'application/json',
    ...headers,
  };

  if (body !== undefined && body !== null) {
    requestHeaders['Content-Type'] = 'application/json';
  }

  if (token) {
    requestHeaders.Authorization = `Bearer ${token}`;
  }

  const url = path.startsWith('http') ? path : `${BASE_URL}${path}`;

  try {
    const response = await fetch(url, {
      method,
      headers: requestHeaders,
      body: body !== undefined && body !== null ? JSON.stringify(body) : undefined,
      signal: controller.signal,
    });

    const parsed = await parseResponse(response);

    if (!response.ok) {
      const error = createServiceError(
        parsed?.detail || parsed?.message || 'Request failed.',
        response.status,
        parsed?.details || parsed
      );

      if (response.status === 401 && unauthorizedHandler) {
        unauthorizedHandler(error);
      }

      throw error;
    }

    return parsed;
  } catch (error) {
    if (error.name === 'AbortError') {
      throw createServiceError('Request timed out.', 408);
    }

    if (error.message && error.status) {
      throw error;
    }

    throw createServiceError(error.message || 'Network error.', 0);
  } finally {
    clearTimeout(timeout);
  }
};
