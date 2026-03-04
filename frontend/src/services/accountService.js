import { ROLES } from '../config/roles';
import { USE_MOCK } from '../config/env';
import { ACCOUNT_STATUS } from '../utils/constants';
import { apiRequest, createServiceError } from './apiClient';
import { addLog, clone, mockState, nextId, simulateLatency } from './mockStore';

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

export const listAccountsByClient = async (clientId, viewer) => {
  if (USE_MOCK) {
    await simulateLatency(160, 300);
    getClientForAccountAccess(clientId, viewer);

    const accounts = mockState.accounts
      .filter((entry) => entry.clientId === clientId)
      .sort((a, b) => new Date(b.openedAt).getTime() - new Date(a.openedAt).getTime())
      .map(clone);

    return { items: accounts, total: accounts.length };
  }

  return apiRequest(`/api/clients/${clientId}/accounts`);
};

export const createAccount = async ({ clientId, type, currency, initialDeposit }, viewer) => {
  if (USE_MOCK) {
    await simulateLatency();

    const client = getClientForAccountAccess(clientId, viewer);

    const account = {
      id: nextId('account'),
      clientId,
      type,
      currency,
      status: ACCOUNT_STATUS.OPEN,
      openedAt: new Date().toISOString(),
      balance: Number(initialDeposit || 0),
    };

    mockState.accounts.unshift(account);

    addLog({
      clientId,
      accountId: account.id,
      action: 'account_created',
      message: `Account ${account.id} (${type}) created for ${client.fullName}`,
      actorId: viewer?.id || null,
    });

    return clone(account);
  }

  return apiRequest('/api/accounts', {
    method: 'POST',
    body: { clientId, type, currency, initialDeposit },
  });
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

  return apiRequest(`/api/accounts/${accountId}`, {
    method: 'DELETE',
  });
};

export const getAccountById = async (accountId, viewer) => {
  if (USE_MOCK) {
    await simulateLatency(180, 320);

    const { account } = getAccountWithAccess(accountId, viewer);
    return clone(account);
  }

  return apiRequest(`/api/accounts/${accountId}`);
};
