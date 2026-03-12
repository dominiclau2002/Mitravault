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

export const BASE_URL = import.meta.env.VITE_API_BASE_URL || 'http://localhost:8000';
export const USE_MOCK = parseBoolean(import.meta.env.VITE_USE_MOCK, false);
export const REQUEST_TIMEOUT_MS = parseNumber(import.meta.env.VITE_REQUEST_TIMEOUT_MS, 10000);
