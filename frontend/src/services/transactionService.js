import { ROLES } from '../config/roles';
import { USE_MOCK } from '../config/env';
import { DEFAULT_PAGE_SIZE } from '../utils/constants';
import { apiRequest, createServiceError } from './apiClient';
import { clone, mockState, simulateLatency } from './mockStore';

const isPrivilegedViewer = (viewer) => viewer?.role === ROLES.ROOT || viewer?.role === ROLES.ADMIN;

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

export const listTransactions = async ({
  viewer,
  accountId,
  clientId,
  type = 'all',
  dateFrom,
  dateTo,
  minAmount,
  maxAmount,
  page = 1,
  pageSize = DEFAULT_PAGE_SIZE,
} = {}) => {
  if (USE_MOCK) {
    await simulateLatency();

    let transactions = filterForViewer(mockState.transactions, viewer);

    if (accountId) {
      transactions = transactions.filter((entry) => entry.accountId === accountId);
    }

    if (clientId) {
      const accountIds = mockState.accounts
        .filter((entry) => entry.clientId === clientId)
        .map((entry) => entry.id);
      transactions = transactions.filter((entry) => accountIds.includes(entry.accountId));
    }

    if (type !== 'all') {
      transactions = transactions.filter((entry) => entry.type === type);
    }

    if (dateFrom) {
      const fromTime = new Date(dateFrom).getTime();
      transactions = transactions.filter((entry) => new Date(entry.timestamp).getTime() >= fromTime);
    }

    if (dateTo) {
      const toTime = new Date(dateTo).getTime();
      transactions = transactions.filter((entry) => new Date(entry.timestamp).getTime() <= toTime);
    }

    if (minAmount !== '' && minAmount !== undefined) {
      const min = Number(minAmount);
      if (Number.isFinite(min)) {
        transactions = transactions.filter((entry) => Number(entry.amount) >= min);
      }
    }

    if (maxAmount !== '' && maxAmount !== undefined) {
      const max = Number(maxAmount);
      if (Number.isFinite(max)) {
        transactions = transactions.filter((entry) => Number(entry.amount) <= max);
      }
    }

    transactions = transactions.sort(
      (a, b) => new Date(b.timestamp).getTime() - new Date(a.timestamp).getTime()
    );

    const total = transactions.length;
    const start = (page - 1) * pageSize;
    const paged = transactions.slice(start, start + pageSize).map(clone);

    return {
      items: paged,
      total,
      page,
      pageSize,
    };
  }

  const resolvedClientId = String(clientId || accountId || '').trim();
  if (!resolvedClientId) {
    return {
      items: [],
      total: 0,
      page,
      pageSize,
    };
  }

  const params = new URLSearchParams({ clientId: resolvedClientId });
  const response = await apiRequest(`/api/transactions?${params.toString()}`);
  const items = Array.isArray(response) ? response : [];

  return {
    items,
    total: items.length,
    page,
    pageSize,
  };
};

export const getTransactionById = async (transactionId, viewer) => {
  if (USE_MOCK) {
    await simulateLatency(150, 260);

    const transaction = mockState.transactions.find((entry) => entry.id === transactionId);
    if (!transaction) {
      throw createServiceError('Transaction not found.', 404);
    }

    if (!canViewAccount(transaction.accountId, viewer)) {
      throw createServiceError('You do not have access to this transaction.', 403);
    }

    return clone(transaction);
  }

  return apiRequest(`/api/transactions/${transactionId}`);
};

export const getRecentTransactions = async ({ accountId, limit = 5, viewer }) => {
  if (USE_MOCK) {
    await simulateLatency(130, 250);

    if (!canViewAccount(accountId, viewer)) {
      throw createServiceError('You do not have access to this account transactions.', 403);
    }

    const items = mockState.transactions
      .filter((entry) => entry.accountId === accountId)
      .sort((a, b) => new Date(b.timestamp).getTime() - new Date(a.timestamp).getTime())
      .slice(0, limit)
      .map(clone);

    return { items, total: items.length };
  }

  return apiRequest(`/api/accounts/${accountId}/transactions?limit=${limit}`);
};
