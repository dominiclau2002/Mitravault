import { ROLES } from '../config/roles';
import { USE_MOCK } from '../config/env';
import { DEFAULT_PAGE_SIZE } from '../utils/constants';
import { getRiskLevel } from '../utils/formatters';
import { apiRequest, createServiceError } from './apiClient';
import { getAccountById } from './accountService';
import { listClients } from './clientService';
import { clone, mockState, simulateLatency } from './mockStore';

const TYPE_LABEL_TO_CODE = {
  DEBIT: 'D',
  DEPOSIT: 'D',
  CREDIT: 'C',
  WITHDRAWAL: 'W',
  TRANSFER: 'T',
};

const STATUS_LABEL_TO_CODE = {
  POSTED: 'COMPLETED',
  COMPLETE: 'COMPLETED',
  COMPLETED: 'COMPLETED',
  PENDING: 'PENDING',
  FAILED: 'FAILED',
  FAIL: 'FAILED',
  APPROVED: 'APPROVED',
  PENDING_REVIEW: 'PENDING_REVIEW',
  REJECTED: 'REJECTED',
};

const IGNORED_LOOKUP_STATUSES = new Set([400, 403, 404]);

const normalizeType = (value) => {
  const normalized = String(value || '').trim().toUpperCase();
  if (!normalized) {
    return '';
  }

  if (normalized.length === 1) {
    return normalized;
  }

  return TYPE_LABEL_TO_CODE[normalized] || normalized;
};

const normalizeStatus = (value) => {
  const normalized = String(value || '').trim().toUpperCase().replace(/[\s-]+/g, '_');
  if (!normalized) {
    return '';
  }

  if (normalized === 'ALL') {
    return 'ALL';
  }

  return STATUS_LABEL_TO_CODE[normalized] || normalized;
};

const toDateOnly = (value) => {
  if (!value) {
    return '';
  }

  if (typeof value === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(value.trim())) {
    return value.trim();
  }

  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return '';
  }

  return date.toISOString().slice(0, 10);
};

const getTransactionTime = (transaction) => {
  const source = transaction?.timestamp ?? transaction?.createdAt ?? transaction?.date;
  const time = new Date(source).getTime();
  return Number.isNaN(time) ? null : time;
};

const getTransactionDate = (transaction) =>
  toDateOnly(transaction?.date ?? transaction?.timestamp ?? transaction?.createdAt);

const normalizeSearchValue = (value) => String(value || '').trim().toLowerCase();
const toLookupId = (value) => String(value || '').trim();

const getClientDisplayName = (client) => {
  const fullName = String(client?.fullName || '').trim();
  if (fullName) {
    return fullName;
  }

  const firstName = String(client?.firstName || '').trim();
  const lastName = String(client?.lastName || '').trim();
  return `${firstName} ${lastName}`.trim();
};

const buildClientLookup = (clients) => {
  const lookup = new Map();
  (clients || []).forEach((client) => {
    const resolvedId = toLookupId(client?.id ?? client?.clientId);
    if (resolvedId) {
      lookup.set(resolvedId, client);
    }
  });
  return lookup;
};

const buildAccountLookup = (accounts) => {
  const lookup = new Map();
  (accounts || []).forEach((account) => {
    const resolvedId = toLookupId(account?.id ?? account?.accountID);
    if (resolvedId) {
      lookup.set(resolvedId, account);
    }
  });
  return lookup;
};

const getClientIdByAccount = (accountId, accountLookup = null) => {
  const normalizedAccountId = toLookupId(accountId);
  if (!normalizedAccountId) {
    return '';
  }

  const account = accountLookup?.get(normalizedAccountId)
    || mockState.accounts.find((entry) => toLookupId(entry?.id) === normalizedAccountId);

  return toLookupId(account?.clientId ?? account?.clientID);
};

const normalizeTransaction = (transaction, accountLookup = null) => {
  const transactionId = toLookupId(transaction?.transactionId ?? transaction?.id);
  const accountId = toLookupId(transaction?.accountId ?? transaction?.accountID);
  const clientId = toLookupId(transaction?.clientId || getClientIdByAccount(accountId, accountLookup));
  const timestamp = transaction?.timestamp ?? transaction?.createdAt ?? transaction?.date ?? null;

  return {
    ...transaction,
    id: transactionId,
    transactionId,
    clientId,
    accountId,
    type: normalizeType(transaction?.type),
    status: normalizeStatus(transaction?.status),
    date: toDateOnly(transaction?.date || timestamp),
    timestamp,
    country: transaction?.country || null,
    riskScore: transaction?.riskScore ?? null,
    triggeredSignals: transaction?.triggeredSignals || null,
    aiExplanation: transaction?.aiExplanation || null,
    aiExplanationGeneratedAt: transaction?.aiExplanationGeneratedAt ?? null,
  };
};

const matchesSearchFilter = (transaction, normalizedSearch, clientLookup) => {
  if (!normalizedSearch) {
    return true;
  }

  const clientName = normalizeSearchValue(getClientDisplayName(clientLookup?.get(transaction.clientId)));

  return (
    normalizeSearchValue(transaction.clientId).includes(normalizedSearch)
    || normalizeSearchValue(transaction.accountId).includes(normalizedSearch)
    || normalizeSearchValue(transaction.transactionId).includes(normalizedSearch)
    || clientName.includes(normalizedSearch)
  );
};

const applyCommonFilters = ({
  transactions,
  clientLookup,
  clientId,
  search,
  type,
  status,
  dateFrom,
  dateTo,
  minAmount,
  maxAmount,
  riskLevel,
}) => {
  const normalizedSearch = normalizeSearchValue(search);
  const normalizedClientId = toLookupId(clientId);
  const normalizedType = normalizeType(type);
  const normalizedStatus = normalizeStatus(status);
  const normalizedDateFrom = toDateOnly(dateFrom);
  const normalizedDateTo = toDateOnly(dateTo);

  let filtered = [...transactions];

  if (normalizedClientId) {
    filtered = filtered.filter((entry) => entry.clientId === normalizedClientId);
  }

  if (normalizedSearch) {
    filtered = filtered.filter((entry) => matchesSearchFilter(entry, normalizedSearch, clientLookup));
  }

  if (normalizedType && normalizedType !== 'ALL') {
    filtered = filtered.filter((entry) => normalizeType(entry.type) === normalizedType);
  }

  if (normalizedStatus && normalizedStatus !== 'ALL') {
    filtered = filtered.filter((entry) => normalizeStatus(entry.status) === normalizedStatus);
  }

  if (normalizedDateFrom) {
    filtered = filtered.filter((entry) => {
      const entryDate = getTransactionDate(entry);
      return entryDate && entryDate >= normalizedDateFrom;
    });
  }

  if (normalizedDateTo) {
    filtered = filtered.filter((entry) => {
      const entryDate = getTransactionDate(entry);
      return entryDate && entryDate <= normalizedDateTo;
    });
  }

  if (minAmount !== '' && minAmount !== undefined) {
    const min = Number(minAmount);
    if (Number.isFinite(min)) {
      filtered = filtered.filter((entry) => Number(entry.amount) >= min);
    }
  }

  if (maxAmount !== '' && maxAmount !== undefined) {
    const max = Number(maxAmount);
    if (Number.isFinite(max)) {
      filtered = filtered.filter((entry) => Number(entry.amount) <= max);
    }
  }

  const normalizedRiskLevel = String(riskLevel || '').trim().toLowerCase();
  if (normalizedRiskLevel && normalizedRiskLevel !== 'all') {
    filtered = filtered.filter((entry) => getRiskLevel(entry.riskScore) === normalizedRiskLevel);
  }

  return filtered;
};

const sortTransactions = (transactions, sortBy = 'date', sortDirection = 'desc') => {
  const direction = String(sortDirection || '').toLowerCase() === 'asc' ? 1 : -1;
  const key = String(sortBy || 'date').trim();

  const compareText = (left, right) => left.localeCompare(right, undefined, { numeric: true, sensitivity: 'base' });

  return [...transactions].sort((a, b) => {
    if (key === 'amount') {
      const left = Number(a?.amount);
      const right = Number(b?.amount);
      const delta = (Number.isFinite(left) ? left : 0) - (Number.isFinite(right) ? right : 0);
      return delta * direction;
    }

    if (key === 'date') {
      const delta = (getTransactionTime(a) || 0) - (getTransactionTime(b) || 0);
      return delta * direction;
    }

    if (key === 'clientId') {
      return compareText(toLookupId(a?.clientId), toLookupId(b?.clientId)) * direction;
    }

    if (key === 'type') {
      return compareText(normalizeType(a?.type), normalizeType(b?.type)) * direction;
    }

    if (key === 'status') {
      return compareText(normalizeStatus(a?.status), normalizeStatus(b?.status)) * direction;
    }

    if (key === 'riskScore') {
      const left = Number(a?.riskScore) || 0;
      const right = Number(b?.riskScore) || 0;
      return (left - right) * direction;
    }

    return ((getTransactionTime(a) || 0) - (getTransactionTime(b) || 0)) * direction;
  });
};

const dedupeTransactions = (transactions) => {
  const byId = new Map();
  transactions.forEach((entry) => {
    const key = toLookupId(entry.transactionId ?? entry.id)
      || `${toLookupId(entry.clientId)}|${toLookupId(entry.accountId)}|${toLookupId(entry.date)}|${entry.amount}|${toLookupId(entry.timestamp)}`;
    if (!key) {
      return;
    }

    if (!byId.has(key)) {
      byId.set(key, entry);
    }
  });

  return Array.from(byId.values());
};

const isIgnorableLookupError = (error) => IGNORED_LOOKUP_STATUSES.has(Number(error?.status));

const fetchTransactionsByClientId = async (clientId) => {
  const resolvedClientId = toLookupId(clientId);
  if (!resolvedClientId) {
    return [];
  }

  const params = new URLSearchParams({ clientId: resolvedClientId });

  try {
    const response = await apiRequest(`/api/v1/transactions?${params.toString()}`);
    return Array.isArray(response) ? response : [];
  } catch (error) {
    if (isIgnorableLookupError(error)) {
      return [];
    }
    throw error;
  }
};

const fetchTransactionsForAuthenticatedAgent = async () => {
  const response = await apiRequest('/api/v1/transactions/agent');
  return Array.isArray(response) ? response : [];
};

const fetchAllAdminTransactions = async () => {
  const items = [];
  let cursor = null;
  const pageLimit = 500;
  const maxPages = 60;
  for (let i = 0; i < maxPages; i += 1) {
    const params = new URLSearchParams();
    params.set('limit', String(pageLimit));
    if (cursor) {
      params.set('cursor', cursor);
    }
    const response = await apiRequest(`/api/v1/transactions/admin?${params.toString()}`);
    const batch = Array.isArray(response?.items) ? response.items : [];
    items.push(...batch);
    const next = response?.nextCursor;
    if (!next || !batch.length) {
      break;
    }
    cursor = next;
  }
  return items;
};

const fetchTransactionsByAccountId = async (accountId, limit = 5000) => {
  const resolvedAccountId = toLookupId(accountId);
  if (!resolvedAccountId) {
    return [];
  }

  try {
    const response = await apiRequest(`/api/v1/accounts/${resolvedAccountId}/transactions?limit=${limit}`);

    if (Array.isArray(response)) {
      return response.map((entry) => ({ ...entry, accountId: entry?.accountId ?? resolvedAccountId }));
    }

    if (Array.isArray(response?.items)) {
      return response.items.map((entry) => ({ ...entry, accountId: entry?.accountId ?? resolvedAccountId }));
    }

    return [];
  } catch (error) {
    if (isIgnorableLookupError(error)) {
      return [];
    }
    throw error;
  }
};

const resolveRemoteCandidates = async ({ searchTerm, explicitClientId, viewer }) => {
  const candidateClientIds = new Set();
  const clientLookup = new Map();
  const rememberClient = (client) => {
    const resolvedId = toLookupId(client?.id ?? client?.clientId);
    if (!resolvedId) {
      return;
    }

    candidateClientIds.add(resolvedId);
    clientLookup.set(resolvedId, client);
  };

  const normalizedExplicitClientId = toLookupId(explicitClientId);
  if (normalizedExplicitClientId) {
    candidateClientIds.add(normalizedExplicitClientId);
  }

  const normalizedSearchTerm = toLookupId(searchTerm);
  let resolvedAccountId = '';

  if (!normalizedSearchTerm) {
    if (normalizedExplicitClientId) {
      return {
        candidateClientIds: Array.from(candidateClientIds),
        clientLookup,
        resolvedAccountId,
      };
    }

    try {
      const response = await listClients({
        sortBy: 'id',
        sortDirection: 'asc',
        viewer,
      });
      (response?.items || []).forEach(rememberClient);
    } catch (error) {
      if (!isIgnorableLookupError(error)) {
        throw error;
      }
    }

    return {
      candidateClientIds: Array.from(candidateClientIds),
      clientLookup,
      resolvedAccountId,
    };
  }

  candidateClientIds.add(normalizedSearchTerm);

  try {
    const account = await getAccountById(normalizedSearchTerm, viewer);
    resolvedAccountId = toLookupId(account?.id ?? account?.accountID ?? normalizedSearchTerm);
    const accountClientId = toLookupId(account?.clientId ?? account?.clientID);
    if (accountClientId) {
      candidateClientIds.add(accountClientId);
    }
  } catch (error) {
    if (!isIgnorableLookupError(error)) {
      throw error;
    }
  }

  try {
    const response = await listClients({
      search: normalizedSearchTerm,
      sortBy: 'id',
      sortDirection: 'asc',
      viewer,
    });
    (response?.items || []).forEach(rememberClient);
  } catch (error) {
    if (!isIgnorableLookupError(error)) {
      throw error;
    }
  }

  return {
    candidateClientIds: Array.from(candidateClientIds).filter(Boolean),
    clientLookup,
    resolvedAccountId,
  };
};

const isPrivilegedViewer = (viewer) => viewer?.role === ROLES.ROOT || viewer?.role === ROLES.ADMIN;
const sortClientIds = (ids = []) =>
  [...new Set((ids || []).map((id) => toLookupId(id)).filter(Boolean))]
    .sort((a, b) => a.localeCompare(b, undefined, { numeric: true, sensitivity: 'base' }));

const buildGlobalViewQueryParams = ({
  clientIds = [],
  clientIdMode = 'csv',
  type,
  dateFrom,
  dateTo,
  minAmount,
  maxAmount,
  limit,
} = {}) => {
  const params = new URLSearchParams();
  const normalizedClientIds = (clientIds || []).map((id) => toLookupId(id)).filter(Boolean);

  if (normalizedClientIds.length) {
    if (clientIdMode === 'multi') {
      normalizedClientIds.forEach((id) => params.append('clientId', id));
    } else {
      params.set('clientId', normalizedClientIds.join(','));
    }
  }

  const normalizedType = normalizeType(type);
  if (normalizedType && normalizedType !== 'ALL') {
    params.set('type', normalizedType);
  }

  const normalizedDateFrom = toDateOnly(dateFrom);
  const normalizedDateTo = toDateOnly(dateTo);
  if (normalizedDateFrom) {
    params.set('dateFrom', normalizedDateFrom);
  }
  if (normalizedDateTo) {
    params.set('dateTo', normalizedDateTo);
  }

  if (minAmount !== '' && minAmount !== undefined) {
    params.set('minAmount', String(minAmount));
  }
  if (maxAmount !== '' && maxAmount !== undefined) {
    params.set('maxAmount', String(maxAmount));
  }

  params.set('limit', String(limit));
  return params;
};

const canViewAccount = (accountId, viewer) => {
  const account = mockState.accounts.find((entry) => entry.id === accountId);
  if (!account) {
    return false;
  }

  if (isPrivilegedViewer(viewer)) {
    return true;
  }

  const client = mockState.clients.find((entry) => entry.id === account.clientId);
  if (!client) {
    return false;
  }

  return viewer?.role === ROLES.AGENT && client.agentId === viewer.id;
};

const filterForViewer = (transactions, viewer) => {
  if (isPrivilegedViewer(viewer)) {
    return transactions;
  }

  if (!viewer || viewer.role !== ROLES.AGENT) {
    return [];
  }

  const accessibleClientIds = mockState.clients
    .filter((entry) => entry.agentId === viewer.id)
    .map((entry) => entry.id);
  const accessibleAccountIds = mockState.accounts
    .filter((entry) => accessibleClientIds.includes(entry.clientId))
    .map((entry) => entry.id);

  return transactions.filter((entry) => accessibleAccountIds.includes(entry.accountId));
};

const DEFAULT_BANK_ORIGIN = {
  name: 'Scrooge Global Bank, Singapore',
  countryCode: 'SG',
  latitude: 1.3521,
  longitude: 103.8198,
};

const COUNTRY_COORDINATE_LOOKUP = {
  SG: { latitude: 1.3521, longitude: 103.8198 },
  MY: { latitude: 4.2105, longitude: 101.9758 },
  ID: { latitude: -0.7893, longitude: 113.9213 },
  TH: { latitude: 15.87, longitude: 100.9925 },
  VN: { latitude: 14.0583, longitude: 108.2772 },
  PH: { latitude: 12.8797, longitude: 121.774 },
  JP: { latitude: 36.2048, longitude: 138.2529 },
  KR: { latitude: 35.9078, longitude: 127.7669 },
  CN: { latitude: 35.8617, longitude: 104.1954 },
  IN: { latitude: 20.5937, longitude: 78.9629 },
  AU: { latitude: -25.2744, longitude: 133.7751 },
  NZ: { latitude: -40.9006, longitude: 174.886 },
  US: { latitude: 37.0902, longitude: -95.7129 },
  CA: { latitude: 56.1304, longitude: -106.3468 },
  GB: { latitude: 55.3781, longitude: -3.436 },
  DE: { latitude: 51.1657, longitude: 10.4515 },
  FR: { latitude: 46.2276, longitude: 2.2137 },
  AE: { latitude: 23.4241, longitude: 53.8478 },
  HK: { latitude: 22.3193, longitude: 114.1694 },
};

const MOCK_COUNTRY_CYCLE = ['SG', 'MY', 'ID', 'TH', 'JP', 'US', 'AU', 'GB'];

const toFiniteNumber = (value, fallback = 0) => {
  const numeric = Number(value);
  return Number.isFinite(numeric) ? numeric : fallback;
};

const resolveCountryCoordinate = (countryCode) =>
  COUNTRY_COORDINATE_LOOKUP[String(countryCode || '').trim().toUpperCase()] || COUNTRY_COORDINATE_LOOKUP.SG;

const resolveMockCountryCode = (transaction) => {
  const explicit = toLookupId(transaction?.country).toUpperCase();
  if (explicit) {
    return explicit;
  }

  const accountSeed = toLookupId(transaction?.accountId);
  if (!accountSeed) {
    return 'SG';
  }

  let hash = 0;
  for (const char of accountSeed) {
    hash += char.charCodeAt(0);
  }
  return MOCK_COUNTRY_CYCLE[hash % MOCK_COUNTRY_CYCLE.length];
};

const toDirection = (type) => {
  const normalizedType = normalizeType(type);
  return normalizedType === 'D' || normalizedType === 'C' ? 'INBOUND' : 'OUTBOUND';
};

const normalizeMapFlow = (entry, bank = DEFAULT_BANK_ORIGIN) => {
  const direction = String(entry?.direction || '').toUpperCase() || toDirection(entry?.type);
  const countryCode = toLookupId(
    entry?.countryCode ?? entry?.country_code ?? entry?.country ?? 'SG'
  ).toUpperCase() || 'SG';
  const destination = resolveCountryCoordinate(countryCode);
  const origin = { latitude: toFiniteNumber(bank?.latitude, DEFAULT_BANK_ORIGIN.latitude), longitude: toFiniteNumber(bank?.longitude, DEFAULT_BANK_ORIGIN.longitude) };

  const isInbound = direction === 'INBOUND';
  const from = isInbound ? destination : origin;
  const to = isInbound ? origin : destination;

  return {
    id: toLookupId(entry?.id ?? entry?.transaction_id ?? entry?.transactionId),
    transactionId: toLookupId(entry?.transactionId ?? entry?.transaction_id ?? entry?.id),
    clientId: toLookupId(entry?.clientId ?? entry?.client_id),
    type: normalizeType(entry?.type),
    amount: toFiniteNumber(entry?.amount),
    date: toDateOnly(entry?.date ?? entry?.timestamp ?? entry?.createdAt),
    status: toLookupId(entry?.status).toUpperCase(),
    countryCode,
    timestamp: entry?.timestamp ?? entry?.createdAt ?? null,
    direction: isInbound ? 'INBOUND' : 'OUTBOUND',
    fromLatitude: toFiniteNumber(entry?.fromLatitude ?? entry?.from_latitude, from.latitude),
    fromLongitude: toFiniteNumber(entry?.fromLongitude ?? entry?.from_longitude, from.longitude),
    toLatitude: toFiniteNumber(entry?.toLatitude ?? entry?.to_latitude, to.latitude),
    toLongitude: toFiniteNumber(entry?.toLongitude ?? entry?.to_longitude, to.longitude),
    riskScore: entry?.riskScore ?? entry?.risk_score ?? null,
    triggeredSignals: entry?.triggeredSignals ?? entry?.triggered_signals ?? null,
  };
};

const buildGlobalSummary = (items = []) => {
  let inboundCount = 0;
  let outboundCount = 0;
  let inboundAmount = 0;
  let outboundAmount = 0;

  items.forEach((entry) => {
    const direction = String(entry?.direction || '').toUpperCase();
    const amount = toFiniteNumber(entry?.amount);

    if (direction === 'INBOUND') {
      inboundCount += 1;
      inboundAmount += amount;
      return;
    }

    outboundCount += 1;
    outboundAmount += amount;
  });

  return {
    inboundCount,
    outboundCount,
    inboundAmount,
    outboundAmount,
  };
};

const normalizeGlobalViewResponse = (response = {}) => {
  const bank = {
    name: String(response?.bank?.name || DEFAULT_BANK_ORIGIN.name),
    countryCode: toLookupId(response?.bank?.countryCode ?? DEFAULT_BANK_ORIGIN.countryCode).toUpperCase() || 'SG',
    latitude: toFiniteNumber(response?.bank?.latitude, DEFAULT_BANK_ORIGIN.latitude),
    longitude: toFiniteNumber(response?.bank?.longitude, DEFAULT_BANK_ORIGIN.longitude),
  };

  const items = Array.isArray(response?.items)
    ? response.items.map((entry) => normalizeMapFlow(entry, bank))
    : [];

  const fallbackSummary = buildGlobalSummary(items);

  const candidateClientIds = Array.isArray(response?.candidateClientIds)
    ? response.candidateClientIds.map((id) => toLookupId(id)).filter(Boolean)
    : [];

  return {
    bank,
    terrain: response?.terrain?.url
      ? {
        assetId: toFiniteNumber(response?.terrain?.assetId, 0) || null,
        type: String(response?.terrain?.type || '').trim(),
        url: String(response?.terrain?.url || '').trim(),
        accessToken: String(response?.terrain?.accessToken || '').trim(),
      }
      : null,
    summary: {
      inboundCount: toFiniteNumber(response?.summary?.inboundCount, fallbackSummary.inboundCount),
      outboundCount: toFiniteNumber(response?.summary?.outboundCount, fallbackSummary.outboundCount),
      inboundAmount: toFiniteNumber(response?.summary?.inboundAmount, fallbackSummary.inboundAmount),
      outboundAmount: toFiniteNumber(response?.summary?.outboundAmount, fallbackSummary.outboundAmount),
    },
    items,
    total: toFiniteNumber(response?.total, items.length),
    candidateClientIds,
  };
};

export const listTransactions = async ({
  viewer,
  search = '',
  accountId,
  clientId,
  type = 'all',
  status = 'all',
  riskLevel = 'all',
  dateFrom,
  dateTo,
  minAmount,
  maxAmount,
  sortBy = 'date',
  sortDirection = 'asc',
  page = 1,
  pageSize = DEFAULT_PAGE_SIZE,
} = {}) => {
  const searchTerm = toLookupId(search || accountId);

  if (USE_MOCK) {
    await simulateLatency();

    const accountLookup = buildAccountLookup(mockState.accounts);
    const clientLookup = buildClientLookup(mockState.clients);
    const visibleTransactions = filterForViewer(mockState.transactions, viewer).map((entry) =>
      normalizeTransaction(entry, accountLookup)
    );

    const filtered = applyCommonFilters({
      transactions: visibleTransactions,
      clientLookup,
      clientId,
      search: searchTerm,
      type,
      status,
      riskLevel,
      dateFrom,
      dateTo,
      minAmount,
      maxAmount,
    });
    const sorted = sortTransactions(filtered, sortBy, sortDirection);

    const total = sorted.length;
    const start = (page - 1) * pageSize;
    const paged = sorted.slice(start, start + pageSize).map(clone);

    return {
      items: paged,
      total,
      page,
      pageSize,
    };
  }

  if (viewer?.role === ROLES.AGENT) {
    const records = await fetchTransactionsForAuthenticatedAgent();
    let clientLookup = new Map();

    try {
      const clientResponse = await listClients({
        sortBy: 'id',
        sortDirection: 'asc',
        viewer,
      });
      clientLookup = buildClientLookup(clientResponse?.items || []);
    } catch (error) {
      if (!isIgnorableLookupError(error)) {
        throw error;
      }
    }

    const normalized = dedupeTransactions(records.map((entry) => normalizeTransaction(entry)));
    const filtered = applyCommonFilters({
      transactions: normalized,
      clientLookup,
      clientId,
      search: searchTerm,
      type,
      status,
      riskLevel,
      dateFrom,
      dateTo,
      minAmount,
      maxAmount,
    });
    const sorted = sortTransactions(filtered, sortBy, sortDirection);

    const total = sorted.length;
    const start = (page - 1) * pageSize;
    const items = sorted.slice(start, start + pageSize).map(clone);

    return {
      items,
      total,
      page,
      pageSize,
    };
  }

  if (isPrivilegedViewer(viewer)) {
    const records = await fetchAllAdminTransactions();
    const clientLookup = new Map();

    const normalized = dedupeTransactions(records.map((entry) => normalizeTransaction(entry)));
    const filtered = applyCommonFilters({
      transactions: normalized,
      clientLookup,
      clientId,
      search: searchTerm,
      type,
      status,
      riskLevel,
      dateFrom,
      dateTo,
      minAmount,
      maxAmount,
    });
    const sorted = sortTransactions(filtered, sortBy, sortDirection);

    const total = sorted.length;
    const start = (page - 1) * pageSize;
    const items = sorted.slice(start, start + pageSize).map(clone);

    return {
      items,
      total,
      page,
      pageSize,
    };
  }

  const { candidateClientIds, clientLookup, resolvedAccountId } = await resolveRemoteCandidates({
    searchTerm,
    explicitClientId: clientId,
    viewer,
  });

  let records = [];

  if (resolvedAccountId && searchTerm) {
    records = await fetchTransactionsByAccountId(resolvedAccountId);
  }

  if (!records.length) {
    const batches = await Promise.all(candidateClientIds.map((id) => fetchTransactionsByClientId(id)));
    records = batches.flat();
  }

  const normalized = dedupeTransactions(records.map((entry) => normalizeTransaction(entry)));
  const filtered = applyCommonFilters({
    transactions: normalized,
    clientLookup,
    clientId,
    search: searchTerm,
    type,
    status,
    riskLevel,
    dateFrom,
    dateTo,
    minAmount,
    maxAmount,
  });
  const sorted = sortTransactions(filtered, sortBy, sortDirection);

  const total = sorted.length;
  const start = (page - 1) * pageSize;
  const items = sorted.slice(start, start + pageSize).map(clone);

  return {
    items,
    total,
    page,
    pageSize,
  };
};

export const getTransactionGlobalView = async ({
  viewer,
  search = '',
  clientId,
  type = 'all',
  status = 'all',
  dateFrom,
  dateTo,
  minAmount,
  maxAmount,
  limit = 600,
} = {}) => {
  const searchTerm = toLookupId(search);
  const normalizedLimit = Math.min(
    1500,
    Math.max(1, Number.isFinite(Number(limit)) ? Math.floor(Number(limit)) : 600)
  );

  if (USE_MOCK) {
    await simulateLatency(220, 420);

    const accountLookup = buildAccountLookup(mockState.accounts);
    const clientLookup = buildClientLookup(mockState.clients);
    const visibleTransactions = filterForViewer(mockState.transactions, viewer)
      .map((entry) => normalizeTransaction({ ...entry, country: resolveMockCountryCode(entry) }, accountLookup));

    const filtered = applyCommonFilters({
      transactions: visibleTransactions,
      clientLookup,
      clientId,
      search: searchTerm,
      type,
      status,
      riskLevel: 'all',
      dateFrom,
      dateTo,
      minAmount,
      maxAmount,
    });
    const sorted = sortTransactions(filtered, 'date', 'desc').slice(0, normalizedLimit);

    const items = sorted.map((entry) => normalizeMapFlow(entry, DEFAULT_BANK_ORIGIN));
    const candidateClientIds = Array.from(
      new Set(sorted.map((entry) => toLookupId(entry?.clientId)).filter(Boolean))
    );
    return {
      bank: DEFAULT_BANK_ORIGIN,
      terrain: null,
      summary: buildGlobalSummary(items),
      items: items.map(clone),
      total: items.length,
      candidateClientIds,
    };
  }

  if (viewer?.role === ROLES.ROOT || viewer?.role === ROLES.ADMIN) {
    const params = new URLSearchParams();
    const normalizedType = normalizeType(type);
    if (normalizedType && normalizedType !== 'ALL') {
      params.set('type', normalizedType);
    }

    const normalizedDateFrom = toDateOnly(dateFrom);
    const normalizedDateTo = toDateOnly(dateTo);

    if (normalizedDateFrom) {
      params.set('dateFrom', normalizedDateFrom);
    }

    if (normalizedDateTo) {
      params.set('dateTo', normalizedDateTo);
    }

    if (minAmount !== '' && minAmount !== undefined) {
      params.set('minAmount', String(minAmount));
    }

    if (maxAmount !== '' && maxAmount !== undefined) {
      params.set('maxAmount', String(maxAmount));
    }

    params.set('limit', String(normalizedLimit));

    const response = await apiRequest(`/api/v1/transactions/admin/global-view?${params.toString()}`);
    const normalizedResponse = normalizeGlobalViewResponse(response);

    const normalizedStatus = normalizeStatus(status);
    const items =
      !normalizedStatus || normalizedStatus === 'ALL'
        ? normalizedResponse.items
        : normalizedResponse.items.filter((entry) => normalizeStatus(entry?.status) === normalizedStatus);

    const candidateClientIds = [
      ...new Set(items.map((entry) => toLookupId(entry?.clientId)).filter(Boolean)),
    ].sort((a, b) => a.localeCompare(b, undefined, { numeric: true, sensitivity: 'base' }));

    if (!normalizedStatus || normalizedStatus === 'ALL') {
      return { ...normalizedResponse, items, candidateClientIds, total: items.length };
    }

    return {
      ...normalizedResponse,
      candidateClientIds,
      items,
      total: items.length,
      summary: buildGlobalSummary(items),
    };
  }

  const { candidateClientIds } = await resolveRemoteCandidates({
    searchTerm,
    explicitClientId: clientId,
    viewer,
  });

  const uniqueClientIds = sortClientIds(candidateClientIds);
  if (!uniqueClientIds.length) {
    return normalizeGlobalViewResponse({});
  }

  // Primary mode: comma-separated client IDs for ALB/Lambda environments that flatten duplicate keys.
  const csvParams = buildGlobalViewQueryParams({
    clientIds: uniqueClientIds,
    clientIdMode: 'csv',
    type,
    dateFrom,
    dateTo,
    minAmount,
    maxAmount,
    limit: normalizedLimit,
  });

  let normalizedResponse = normalizeGlobalViewResponse(
    await apiRequest(`/api/v1/transactions/global-view?${csvParams.toString()}`)
  );

  if (!normalizedResponse.items.length && uniqueClientIds.length > 1) {
    // Compatibility retry for deployments that only support repeated query keys.
    const multiParams = buildGlobalViewQueryParams({
      clientIds: uniqueClientIds,
      clientIdMode: 'multi',
      type,
      dateFrom,
      dateTo,
      minAmount,
      maxAmount,
      limit: normalizedLimit,
    });

    try {
      const retried = normalizeGlobalViewResponse(
        await apiRequest(`/api/v1/transactions/global-view?${multiParams.toString()}`)
      );
      if (retried.items.length) {
        normalizedResponse = retried;
      }
    } catch (error) {
      if (!isIgnorableLookupError(error)) {
        throw error;
      }
    }
  }

  if (!normalizedResponse.items.length && viewer?.role === ROLES.AGENT) {
    // Last-resort resilience: derive globe flows from the authenticated agent feed.
    try {
      const agentRecords = await fetchTransactionsForAuthenticatedAgent();
      const normalizedAgentTransactions = dedupeTransactions(
        agentRecords.map((entry) => normalizeTransaction(entry))
      );
      const fallbackFiltered = applyCommonFilters({
        transactions: normalizedAgentTransactions,
        clientLookup: new Map(),
        clientId,
        search: searchTerm,
        type,
        status: 'all',
        riskLevel: 'all',
        dateFrom,
        dateTo,
        minAmount,
        maxAmount,
      });
      const fallbackItems = sortTransactions(fallbackFiltered, 'date', 'desc')
        .slice(0, normalizedLimit)
        .map((entry) => normalizeMapFlow(entry, normalizedResponse.bank || DEFAULT_BANK_ORIGIN));

      if (fallbackItems.length) {
        normalizedResponse = {
          ...normalizedResponse,
          items: fallbackItems,
          total: fallbackItems.length,
          summary: buildGlobalSummary(fallbackItems),
        };
      }
    } catch (error) {
      if (!isIgnorableLookupError(error)) {
        throw error;
      }
    }
  }

  const normalizedStatus = normalizeStatus(status);
  if (!normalizedStatus || normalizedStatus === 'ALL') {
    return { ...normalizedResponse, candidateClientIds: uniqueClientIds };
  }

  const items = normalizedResponse.items.filter((entry) => normalizeStatus(entry?.status) === normalizedStatus);
  const filteredCandidateIds = sortClientIds(items.map((entry) => entry?.clientId));

  return {
    ...normalizedResponse,
    candidateClientIds: filteredCandidateIds.length ? filteredCandidateIds : uniqueClientIds,
    items,
    total: items.length,
    summary: buildGlobalSummary(items),
  };
};

export const listPendingFraudReviews = async () => {
  const response = await apiRequest('/api/v1/fraud/pending');
  return Array.isArray(response) ? response : [];
};

const FRAUD_RESOLVE_ACTIONS = new Set(['APPROVE', 'BLOCK', 'EMAIL_NOTIFY']);

export const resolveFraudReview = async (transactionId, action) => {
  const id = toLookupId(transactionId);
  if (!id) {
    throw createServiceError('Transaction ID is required.', 400);
  }

  const normalized = String(action || '').trim().toUpperCase();
  if (!FRAUD_RESOLVE_ACTIONS.has(normalized)) {
    throw createServiceError('Invalid fraud review action.', 400);
  }

  const response = await apiRequest(`/api/v1/fraud/${encodeURIComponent(id)}/resolve`, {
    method: 'POST',
    body: { action: normalized },
  });

  return normalizeTransaction(response);
};

export const getTransactionById = async (transactionId, viewer) => {
  if (USE_MOCK) {
    await simulateLatency(150, 260);

    const transaction = mockState.transactions.find(
      (entry) => entry.id === transactionId || entry.transactionId === transactionId
    );
    if (!transaction) {
      throw createServiceError('Transaction not found.', 404);
    }

    if (!canViewAccount(transaction.accountId, viewer)) {
      throw createServiceError('You do not have access to this transaction.', 403);
    }

    return normalizeTransaction(clone(transaction));
  }

  const response = await apiRequest(`/api/v1/transactions/${transactionId}`);
  return normalizeTransaction(response);
};

export const getRecentTransactions = async ({ accountId, limit = 5, viewer }) => {
  if (USE_MOCK) {
    await simulateLatency(130, 250);

    if (!canViewAccount(accountId, viewer)) {
      throw createServiceError('You do not have access to this account transactions.', 403);
    }

    const items = mockState.transactions
      .filter((entry) => entry.accountId === accountId)
      .sort((a, b) => (getTransactionTime(b) || 0) - (getTransactionTime(a) || 0))
      .slice(0, limit)
      .map((entry) => normalizeTransaction(clone(entry)));

    return { items, total: items.length };
  }

  const response = await apiRequest(`/api/v1/accounts/${accountId}/transactions?limit=${limit}`);

  if (Array.isArray(response)) {
    const items = response.map((entry) => normalizeTransaction(entry));
    return { items, total: items.length };
  }

  if (Array.isArray(response?.items)) {
    return {
      ...response,
      items: response.items.map((entry) => normalizeTransaction(entry)),
    };
  }

  return response;
};
