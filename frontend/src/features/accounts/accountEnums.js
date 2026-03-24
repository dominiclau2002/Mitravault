export const ACCOUNT_TYPE_OPTIONS = ['CHECKING', 'SAVINGS', 'BUSINESS', 'INVESTMENT', 'OTHER'];

export const ACCOUNT_STATUS_OPTIONS = ['ACTIVE', 'INACTIVE', 'PENDING', 'CLOSED'];

export const CURRENCY_OPTIONS = [
  'OTHER',
  'USD',
  'EUR',
  'GBP',
  'CAD',
  'AUD',
  'JPY',
  'CHF',
  'NZD',
  'SEK',
  'DKK',
  'PLN',
  'NOK',
  'HUF',
  'CZK',
  'ILS',
  'MXN',
  'BRL',
  'KRW',
  'TWD',
  'THB',
  'PHP',
  'IDR',
  'MYR',
  'INR',
  'HKD',
  'SGD',
  'VND',
  'TRY',
  'RON',
  'BGN',
  'RUB',
  'HRK',
  'ZAR',
  'SAR',
  'AED',
  'ARS',
  'KWD',
  'QAR',
  'COP',
  'PEN',
  'UYU',
  'VEF',
  'BOB',
  'BAM',
  'BDT',
  'BHD',
  'BIF',
  'BYR',
  'CLP',
  'CVE',
  'DJF',
  'GNF',
  'ISK',
  'IRR',
  'IQD',
  'JOD',
  'KMF',
  'KPW',
];

export const formatEnumLabel = (value) => {
  const normalized = String(value || '').trim();
  if (!normalized) {
    return '-';
  }

  return normalized[0] + normalized.slice(1).toLowerCase();
};
