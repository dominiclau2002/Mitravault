export const formatCurrency = (amount, currency = 'SGD') => {
  const value = Number(amount || 0);

  try {
    return new Intl.NumberFormat('en-SG', {
      style: 'currency',
      currency,
      minimumFractionDigits: 2,
      maximumFractionDigits: 2,
    }).format(value);
  } catch {
    return value.toFixed(2);
  }
};

export const formatDateTime = (value) => {
  if (!value) {
    return '-';
  }

  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return '-';
  }

  return new Intl.DateTimeFormat('en-SG', {
    dateStyle: 'medium',
    timeStyle: 'short',
  }).format(date);
};

export const formatDate = (value) => {
  if (!value) {
    return '-';
  }

  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return '-';
  }

  return new Intl.DateTimeFormat('en-SG', {
    dateStyle: 'medium',
  }).format(date);
};

export const formatTransactionType = (value) => {
  const normalized = String(value || '').trim().toUpperCase();

  if (!normalized) {
    return '-';
  }

  if (normalized === 'D' || normalized === 'DEPOSIT' || normalized === 'C' || normalized === 'CREDIT') {
    return 'Deposit';
  }

  if (
    normalized === 'W' ||
    normalized === 'WITHDRAWAL' ||
    normalized === 'T' ||
    normalized === 'TRANSFER' ||
    normalized === 'DEBIT'
  ) {
    return 'Withdrawal';
  }

  return normalized;
};

export const formatTransactionStatus = (value) => {
  const normalized = String(value || '').trim().toUpperCase();

  if (!normalized) {
    return '-';
  }

  const canonical = normalized === 'POSTED' ? 'COMPLETED' : normalized;
  const words = canonical.split(/[_\s-]+/).filter(Boolean);

  if (words.length === 0) {
    return '-';
  }

  return words
    .map((word, index) => (index === 0 ? `${word[0]}${word.slice(1).toLowerCase()}` : word.toLowerCase()))
    .join(' ');
};

export const maskNric = (value, visibleLength = 4) => {
  const normalized = String(value || '').trim();

  if (!normalized) {
    return '-';
  }

  const suffix = normalized.slice(-visibleLength);
  const maskedLength = Math.max(normalized.length - visibleLength, 0);

  return `${'*'.repeat(maskedLength)}${suffix}`;
};

export const formatPhone = (value) => {
  const normalized = String(value || '').trim();
  if (!normalized) return '-';
  if (normalized.startsWith('+')) return normalized;
  return `+${normalized}`;
};

export const getRiskLevel = (score) => {
  const numeric = Number(score);
  if (!Number.isFinite(numeric) || numeric <= 33) return 'low';
  if (numeric <= 66) return 'medium';
  return 'high';
};

export const formatRiskLabel = (score) => {
  const level = getRiskLevel(score);
  const labels = { low: 'Low', medium: 'Medium', high: 'High' };
  return labels[level] || 'Low';
};

const SIGNAL_LABELS = {
  Z_SCORE: 'Z-Score',
  VELOCITY: 'Velocity',
  GEO_SHIFT: 'Geo Shift',
};

const SIGNAL_DESCRIPTIONS = {
  Z_SCORE: 'Amount deviates >3\u03C3 from customer baseline',
  VELOCITY: 'High-frequency activity in the last hour',
  GEO_SHIFT: 'Country differs from recent transaction history',
};

export const formatSignalLabel = (signal) =>
  SIGNAL_LABELS[String(signal || '').trim().toUpperCase()] || String(signal || '').trim();

export const getSignalDescription = (signal) =>
  SIGNAL_DESCRIPTIONS[String(signal || '').trim().toUpperCase()] || '';

export const parseTriggeredSignals = (value) =>
  String(value || '')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean);

export const formatCountryCode = (value) => {
  const code = String(value || '').trim().toUpperCase();
  return code || '-';
};
