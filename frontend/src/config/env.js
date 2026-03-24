const parseBoolean = (value, fallback = true) => {
  if (value === undefined) {
    return fallback;
  }

  return String(value).toLowerCase() === 'true';
};

const parseNumber = (value, fallback) => {
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : fallback;
};

export const BASE_URL = import.meta.env.VITE_API_BASE_URL || '';
export const ACCOUNT_API_BASE_URL = import.meta.env.VITE_ACCOUNT_API_BASE_URL || '';
export const USE_MOCK = parseBoolean(import.meta.env.VITE_USE_MOCK, true);
export const USE_CLIENT_API = parseBoolean(import.meta.env.VITE_USE_CLIENT_API, false);
export const USE_REAL_CLIENT_API = USE_CLIENT_API || !USE_MOCK;
export const REQUEST_TIMEOUT_MS = parseNumber(import.meta.env.VITE_REQUEST_TIMEOUT_MS, 10000);
export const CLIENT_API_BASE_PATH = import.meta.env.VITE_CLIENT_API_BASE_PATH || '/api/v1/clients';
export const DEV_TOKEN_ENDPOINT = import.meta.env.VITE_DEV_TOKEN_ENDPOINT || '/dev-cognito/token';
export const COGNITO_ISSUER = import.meta.env.VITE_COGNITO_ISSUER || 'http://localhost:9999';
export const COGNITO_AUDIENCE = import.meta.env.VITE_COGNITO_AUDIENCE || 'client-service';
export const COGNITO_DOMAIN = import.meta.env.VITE_COGNITO_DOMAIN || '';
export const COGNITO_CLIENT_ID = import.meta.env.VITE_COGNITO_CLIENT_ID || '';
export const COGNITO_REDIRECT_URI = import.meta.env.VITE_COGNITO_REDIRECT_URI || '';
export const COGNITO_LOGOUT_URI = import.meta.env.VITE_COGNITO_LOGOUT_URI || '';
export const COGNITO_SCOPE = import.meta.env.VITE_COGNITO_SCOPE || 'openid profile email';

export const USE_COGNITO_AUTH = Boolean(
  COGNITO_DOMAIN && COGNITO_CLIENT_ID && COGNITO_REDIRECT_URI && !USE_MOCK
);
