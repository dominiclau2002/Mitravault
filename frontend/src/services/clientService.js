import { ROLES } from '../config/roles';
import { USE_MOCK } from '../config/env';
import { CLIENT_VERIFICATION_STATUS } from '../utils/constants';
import { apiRequest, createServiceError } from './apiClient';
import { addLog, clone, mockState, nextId, simulateLatency } from './mockStore';

const isPrivilegedViewer = (viewer) => viewer?.role === ROLES.ROOT || viewer?.role === ROLES.ADMIN;

const assertClientAccess = (client, viewer) => {
  if (!client) {
    throw createServiceError('Client not found.', 404);
  }

  if (isPrivilegedViewer(viewer)) {
    return;
  }

  if (!viewer || viewer.role !== ROLES.AGENT || client.agentId !== viewer.id) {
    throw createServiceError('You do not have access to this client.', 403);
  }
};

const sortClients = (clients, sortBy, sortDirection) => {
  const direction = sortDirection === 'asc' ? 1 : -1;

  return [...clients].sort((a, b) => {
    const left = String(a[sortBy] || '');
    const right = String(b[sortBy] || '');
    return left.localeCompare(right) * direction;
  });
};

const toClientShape = (client) => clone(client);

const mapActionToOperation = (action = '') => {
  const normalizedAction = action.toLowerCase();

  if (normalizedAction.includes('create')) {
    return 'CREATE';
  }

  if (normalizedAction.includes('delete')) {
    return 'DELETE';
  }

  return 'UPDATE';
};

const mapActionToEntityType = (action = '') => {
  if (action.startsWith('account_')) {
    return 'ACCOUNT';
  }

  if (action.startsWith('transaction_')) {
    return 'TRANSACTION';
  }

  return 'CLIENT';
};

export const listClients = async ({ search = '', sortBy = 'createdAt', sortDirection = 'desc', viewer } = {}) => {
  if (USE_MOCK) {
    await simulateLatency();

    const normalizedSearch = search.trim().toLowerCase();

    let clients = mockState.clients;
    if (viewer?.role === ROLES.AGENT) {
      clients = clients.filter((item) => item.agentId === viewer.id);
    }

    const filtered = clients.filter((client) => {
      if (!normalizedSearch) {
        return true;
      }

      return (
        client.fullName.toLowerCase().includes(normalizedSearch) ||
        client.email.toLowerCase().includes(normalizedSearch) ||
        client.nric.toLowerCase().includes(normalizedSearch)
      );
    });

    return {
      items: sortClients(filtered, sortBy, sortDirection).map(toClientShape),
      total: filtered.length,
    };
  }

  return apiRequest('/api/clients');
};

export const getClientById = async (clientId, viewer) => {
  if (USE_MOCK) {
    await simulateLatency(180, 320);

    const client = mockState.clients.find((item) => item.id === clientId);
    assertClientAccess(client, viewer);

    return toClientShape(client);
  }

  return apiRequest(`/api/clients/${clientId}`);
};

export const createClient = async (payload, viewer) => {
  if (USE_MOCK) {
    await simulateLatency();

    const agentId = viewer?.role === ROLES.AGENT ? viewer.id : payload.agentId;

    if (!agentId) {
      throw createServiceError('Agent assignment is required.', 400);
    }

    const duplicateNric = mockState.clients.find((item) => item.nric === payload.nric);
    if (duplicateNric) {
      throw createServiceError('Client with this NRIC already exists.', 409);
    }

    const client = {
      id: nextId('client'),
      agentId,
      fullName: payload.fullName,
      nric: payload.nric.toUpperCase(),
      email: payload.email.toLowerCase(),
      phone: payload.phone,
      address: payload.address,
      dob: payload.dob,
      verificationStatus: CLIENT_VERIFICATION_STATUS.PENDING,
      createdAt: new Date().toISOString(),
      updatedAt: new Date().toISOString(),
    };

    mockState.clients.unshift(client);
    addLog({
      clientId: client.id,
      action: 'client_created',
      message: `Client profile created by ${viewer?.email || 'system'}`,
      actorId: viewer?.id || null,
    });

    return toClientShape(client);
  }

  return apiRequest('/api/clients', {
    method: 'POST',
    body: payload,
  });
};

export const updateClient = async (clientId, payload, viewer) => {
  if (USE_MOCK) {
    await simulateLatency();

    const client = mockState.clients.find((item) => item.id === clientId);
    assertClientAccess(client, viewer);

    Object.assign(client, {
      fullName: payload.fullName,
      nric: payload.nric?.toUpperCase(),
      email: payload.email?.toLowerCase(),
      phone: payload.phone,
      address: payload.address,
      dob: payload.dob,
      updatedAt: new Date().toISOString(),
    });

    addLog({
      clientId,
      action: 'client_updated',
      message: `Client profile updated by ${viewer?.email || 'system'}`,
      actorId: viewer?.id || null,
    });

    return toClientShape(client);
  }

  return apiRequest(`/api/clients/${clientId}`, {
    method: 'PUT',
    body: payload,
  });
};

export const verifyClient = async (clientId, payload, viewer) => {
  if (USE_MOCK) {
    await simulateLatency();

    const client = mockState.clients.find((item) => item.id === clientId);
    assertClientAccess(client, viewer);

    client.verificationStatus = CLIENT_VERIFICATION_STATUS.VERIFIED;
    client.updatedAt = new Date().toISOString();

    addLog({
      clientId,
      action: 'client_verified',
      message: `Client verified with docs: ${payload?.documentName || 'nric-front.jpg'}`,
      actorId: viewer?.id || null,
    });

    return toClientShape(client);
  }

  return apiRequest(`/api/clients/${clientId}/verify`, {
    method: 'POST',
    body: payload,
  });
};

export const deleteClient = async (clientId, viewer) => {
  if (USE_MOCK) {
    await simulateLatency();

    const client = mockState.clients.find((item) => item.id === clientId);
    assertClientAccess(client, viewer);

    mockState.clients = mockState.clients.filter((item) => item.id !== clientId);

    const accountIds = mockState.accounts.filter((account) => account.clientId === clientId).map((item) => item.id);
    mockState.accounts = mockState.accounts.filter((account) => account.clientId !== clientId);
    mockState.transactions = mockState.transactions.filter(
      (transaction) => !accountIds.includes(transaction.accountId)
    );

    addLog({
      clientId,
      action: 'client_deleted',
      message: `Client deleted by ${viewer?.email || 'system'}`,
      actorId: viewer?.id || null,
    });

    return { success: true };
  }

  return apiRequest(`/api/clients/${clientId}`, {
    method: 'DELETE',
  });
};

export const getClientActivity = async (clientId, viewer) => {
  if (USE_MOCK) {
    await simulateLatency(120, 240);

    const client = mockState.clients.find((item) => item.id === clientId);
    assertClientAccess(client, viewer);

    return mockState.logs.filter((item) => item.clientId === clientId).map(clone);
  }

  return apiRequest(`/api/clients/${clientId}/logs`);
};

export const getClientSummary = async (viewer) => {
  if (USE_MOCK) {
    await simulateLatency(100, 220);

    let clients = mockState.clients;
    if (viewer?.role === ROLES.AGENT) {
      clients = clients.filter((item) => item.agentId === viewer.id);
    }

    return {
      totalClients: clients.length,
      pendingVerificationCount: clients.filter(
        (item) => item.verificationStatus === CLIENT_VERIFICATION_STATUS.PENDING
      ).length,
    };
  }

  return apiRequest('/api/clients/summary');
};

export const getRecentAgentActivities = async ({ viewer, limit = 12 } = {}) => {
  if (USE_MOCK) {
    await simulateLatency(120, 240);

    if (!viewer) {
      return { items: [], total: 0 };
    }

    const isAgent = viewer.role === ROLES.AGENT;
    const visibleClientIds = new Set(
      mockState.clients
        .filter((client) => isPrivilegedViewer(viewer) || (isAgent && client.agentId === viewer.id))
        .map((client) => client.id)
    );

    const items = mockState.logs
      .filter((log) => visibleClientIds.has(log.clientId))
      .sort((a, b) => new Date(b.timestamp).getTime() - new Date(a.timestamp).getTime())
      .slice(0, limit)
      .map((log) => ({
        id: log.id,
        timestamp: log.timestamp,
        operation: mapActionToOperation(log.action),
        entityType: mapActionToEntityType(log.action),
        summary: log.message,
        agentId: log.actorId || '-',
        details: {
          action: log.action,
          clientId: log.clientId,
          accountId: log.accountId || null,
          actorId: log.actorId || null,
        },
      }));

    return { items, total: items.length };
  }

  // TODO(agent-api): Replace with backend audit endpoint when available.
  return { items: [], total: 0 };
};
