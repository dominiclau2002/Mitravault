import { ROLES } from '../config/roles';
import { ACCOUNT_API_BASE_URL, USE_MOCK } from '../config/env';
import { ACCOUNT_STATUS } from '../utils/constants';
import { apiRequest, createServiceError } from './apiClient';
import { addLog, clone, mockState, nextId, simulateLatency } from './mockStore';
import { ACCOUNT_STATUS_OPTIONS, ACCOUNT_TYPE_OPTIONS, CURRENCY_OPTIONS } from '../features/accounts/accountEnums';

const ACCOUNT_API_BASE_PATH = '/api/v1/accounts';
const LEGACY_ACCOUNT_TYPE_TO_API = {
  CURRENT: 'CHECKING',
  FIXED_DEPOSIT: 'OTHER',
};
const ACCOUNT_TYPE_SET = new Set(ACCOUNT_TYPE_OPTIONS);
const ACCOUNT_STATUS_SET = new Set(ACCOUNT_STATUS_OPTIONS);
const CURRENCY_SET = new Set(CURRENCY_OPTIONS);
const trimTrailingSlash = (value) => String(value || '').replace(/\/+$/, '');
const withAccountBaseUrl = (path) => {
  if (!ACCOUNT_API_BASE_URL) {
    return path;
  }

  return `${trimTrailingSlash(ACCOUNT_API_BASE_URL)}${path}`;
};

const isPrivilegedViewer = (viewer) => viewer?.role === ROLES.ROOT || viewer?.role === ROLES.ADMIN;

const getClientForAccountAccess = (clientId, viewer) => {
  const client = mockState.clients.find((entry) => entry.id === clientId);
  if (!client) {
    throw createServiceError('Client not found.', 404);
  }

  if (isPrivilegedViewer(viewer)) {
    return client;
  }

  if (!viewer || viewer.role !== ROLES.AGENT || client.agentId !== viewer.id) {
    throw createServiceError('You do not have access to this client.', 403);
  }

  return client;
};

const getAccountWithAccess = (accountId, viewer) => {
  const account = mockState.accounts.find((entry) => entry.id === accountId);
  if (!account) {
    throw createServiceError('Account not found.', 404);
  }

  const client = getClientForAccountAccess(account.clientId, viewer);
  return { account, client };
};

const normalizeAccountTypeForApi = (value) => {
  const normalized = String(value || 'SAVINGS').trim().toUpperCase();
  const mapped = LEGACY_ACCOUNT_TYPE_TO_API[normalized] || normalized;

  if (ACCOUNT_TYPE_SET.has(mapped)) {
    return mapped;
  }

  return 'SAVINGS';
};

const normalizeAccountStatusForApi = (value) => {
  const normalized = String(value || 'ACTIVE').trim().toUpperCase();

  if (normalized === 'OPEN') {
    return 'ACTIVE';
  }

  if (normalized === 'CLOSED') {
    return 'CLOSED';
  }

  if (normalized === 'INACTIVE') {
    return 'INACTIVE';
  }

  if (normalized === 'PENDING') {
    return 'PENDING';
  }

  if (ACCOUNT_STATUS_SET.has(normalized)) {
    return normalized;
  }

  return 'ACTIVE';
};

const normalizeCurrencyForApi = (value) => {
  const normalized = String(value || 'SGD').trim().toUpperCase();

  if (CURRENCY_SET.has(normalized)) {
    return normalized;
  }

  return 'SGD';
};

const toUiStatus = (accountStatus) => {
  if (accountStatus === 'ACTIVE' || accountStatus === 'PENDING') {
    return ACCOUNT_STATUS.OPEN;
  }

  return ACCOUNT_STATUS.CLOSED;
};

const toUiAccount = (account) => {
  const accountID = String(account?.accountID ?? account?.id ?? '');
  const clientID = String(account?.clientID ?? account?.clientId ?? '');
  const accountType = String(account?.accountType ?? account?.type ?? '');
  const rawStatus = String(account?.accountStatus ?? account?.status ?? 'ACTIVE')
    .trim()
    .toUpperCase();
  const accountStatus = rawStatus === 'OPEN' ? 'ACTIVE' : rawStatus;
  const openingDate = account?.openingDate || account?.openedAt || null;
  const initialDeposit = Number(account?.initialDeposit ?? account?.balance ?? 0);
  const currency = normalizeCurrencyForApi(account?.currency);
  const branchID = Number(account?.branchID ?? account?.branchId ?? 1);

  return {
    id: accountID,
    accountID,
    clientId: clientID,
    clientID,
    type: accountType,
    accountType,
    status: toUiStatus(accountStatus),
    accountStatus,
    openedAt: openingDate,
    openingDate,
    balance: initialDeposit,
    initialDeposit,
    currency,
    branchId: Number.isFinite(branchID) ? branchID : 1,
    branchID: Number.isFinite(branchID) ? branchID : 1,
  };
};

export const listAccountsByClient = async (clientId, viewer) => {
  if (USE_MOCK) {
    await simulateLatency(160, 300);
    getClientForAccountAccess(clientId, viewer);

    const accounts = mockState.accounts
      .filter((entry) => entry.clientId === clientId)
      .map(toUiAccount)
      .sort((a, b) => new Date(b.openedAt).getTime() - new Date(a.openedAt).getTime())
      .map(clone);

    return { items: accounts, total: accounts.length };
  }

  const response = await apiRequest(withAccountBaseUrl(`${ACCOUNT_API_BASE_PATH}/${clientId}`));
  const accounts = Array.isArray(response)
    ? response
        .map(toUiAccount)
        .sort((a, b) => new Date(b.openedAt).getTime() - new Date(a.openedAt).getTime())
    : [];

  return { items: accounts, total: accounts.length };
};

export const createAccount = async (
  { clientId, type, accountType, accountStatus, currency, initialDeposit, branchID, branchId },
  viewer
) => {
  if (USE_MOCK) {
    await simulateLatency();

    const client = getClientForAccountAccess(clientId, viewer);
    const normalizedType = normalizeAccountTypeForApi(accountType || type);
    const normalizedCurrency = normalizeCurrencyForApi(currency);
    const normalizedAccountStatus = normalizeAccountStatusForApi(accountStatus);
    const normalizedDeposit = Number(initialDeposit || 0);
    const normalizedBranchID = Number(branchID ?? branchId ?? 1);

    const account = {
      id: nextId('account'),
      clientId,
      type: normalizedType,
      currency: normalizedCurrency,
      status: toUiStatus(normalizedAccountStatus),
      openedAt: new Date().toISOString(),
      balance: normalizedDeposit,
      branchID: Number.isFinite(normalizedBranchID) ? normalizedBranchID : 1,
      accountStatus: normalizedAccountStatus,
      initialDeposit: normalizedDeposit,
    };

    mockState.accounts.unshift(account);

    addLog({
      clientId,
      accountId: account.id,
      action: 'account_created',
      message: `Account ${account.id} (${account.type}) created for ${client.fullName}`,
      actorId: viewer?.id || null,
    });

    return clone(toUiAccount(account));
  }

  const requestBody = {
    clientID: String(clientId),
    accountType: normalizeAccountTypeForApi(accountType || type),
    accountStatus: normalizeAccountStatusForApi(accountStatus),
    initialDeposit: Number(initialDeposit || 0),
    currency: normalizeCurrencyForApi(currency),
    branchID: Number(branchID ?? branchId ?? 1) || 1,
  };

  const created = await apiRequest(withAccountBaseUrl(ACCOUNT_API_BASE_PATH), {
    method: 'POST',
    body: requestBody,
  });

  return toUiAccount(created);
};

export const deleteAccount = async (accountId, viewer) => {
  if (USE_MOCK) {
    await simulateLatency();

    const { account, client } = getAccountWithAccess(accountId, viewer);

    mockState.accounts = mockState.accounts.filter((entry) => entry.id !== accountId);
    mockState.transactions = mockState.transactions.filter((entry) => entry.accountId !== accountId);

    addLog({
      clientId: account.clientId,
      accountId,
      action: 'account_deleted',
      message: `Account ${accountId} deleted from client ${client.fullName}`,
      actorId: viewer?.id || null,
    });

    return { success: true };
  }

  return apiRequest(withAccountBaseUrl(`${ACCOUNT_API_BASE_PATH}/${accountId}`), {
    method: 'DELETE',
  });
};

export const getAccountById = async (accountId, viewer) => {
  if (USE_MOCK) {
    await simulateLatency(180, 320);

    const { account } = getAccountWithAccess(accountId, viewer);
    return clone(toUiAccount(account));
  }

  const response = await apiRequest(withAccountBaseUrl(ACCOUNT_API_BASE_PATH));
  const account = Array.isArray(response)
    ? response.map(toUiAccount).find((entry) => String(entry.id) === String(accountId))
    : null;

  if (!account) {
    throw createServiceError('Account not found.', 404);
  }

  return account;
};
