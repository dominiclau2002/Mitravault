import { ROLES } from '../config/roles';
import { CLIENT_API_BASE_PATH, USE_MOCK, USE_REAL_CLIENT_API } from '../config/env';
import { CLIENT_VERIFICATION_STATUS } from '../utils/constants';
import { apiDownload, apiRequest, createServiceError } from './apiClient';
import { addLog, clone, mockState, nextId, simulateLatency } from './mockStore';

const KNOWN_CLIENT_IDS_KEY = 'crm_known_client_ids';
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

const normalizeGender = (value) => {
  const normalized = String(value || '')
    .trim()
    .toLowerCase()
    .replaceAll('_', ' ');

  if (!normalized) {
    return undefined;
  }

  const genderMap = {
    male: 'Male',
    female: 'Female',
    'non-binary': 'Non-binary',
    nonbinary: 'Non-binary',
    'prefer not to say': 'prefer not to say',
  };

  return genderMap[normalized] || value;
};

const splitFullName = (fullName = '') => {
  const parts = String(fullName).trim().split(/\s+/).filter(Boolean);
  return {
    firstName: parts[0] || '',
    lastName: parts.length > 1 ? parts.slice(1).join(' ') : '',
  };
};

const buildFullName = ({ firstName, lastName, fullName }) => {
  const derived = `${String(firstName || '').trim()} ${String(lastName || '').trim()}`.trim();
  return derived || String(fullName || '').trim();
};

const trimIfString = (value) => (typeof value === 'string' ? value.trim() : value);
const normalizeVerificationStatus = (value) =>
  String(value || '')
    .trim()
    .toLowerCase()
    .replace(/\s+/g, '_');
const toUiVerificationStatus = (value) => {
  const normalized = normalizeVerificationStatus(value);
  if (Object.values(CLIENT_VERIFICATION_STATUS).includes(normalized)) {
    return normalized;
  }

  return CLIENT_VERIFICATION_STATUS.NOT_VERIFIED;
};
const toApiVerificationStatus = (value) => {
  const normalized = String(value || '').trim().toUpperCase();
  if (normalized === 'VERIFIED' || normalized === 'REJECTED') {
    return normalized;
  }

  return null;
};

const toClientShape = (client) => clone(client);

const toUiClient = (apiClientResponse) => {
  const firstName = String(apiClientResponse?.firstName || '').trim();
  const lastName = String(apiClientResponse?.lastName || '').trim();
  const fullName = `${firstName} ${lastName}`.trim();

  return {
    id: String(apiClientResponse?.clientId ?? ''),
    clientId: apiClientResponse?.clientId,
    firstName,
    lastName,
    fullName,
    dateOfBirth: apiClientResponse?.dateOfBirth || '',
    dob: apiClientResponse?.dateOfBirth || '',
    gender: apiClientResponse?.gender || '',
    email: apiClientResponse?.email || '',
    phone: apiClientResponse?.phone || '',
    address: apiClientResponse?.address || '',
    city: apiClientResponse?.city || '',
    state: apiClientResponse?.state || '',
    country: apiClientResponse?.country || '',
    postalCode: apiClientResponse?.postalCode || '',
    verificationStatus: toUiVerificationStatus(apiClientResponse?.verificationStatus),
    nric: '',
  };
};

const toApiPayload = (payload = {}) => {
  const nameFromFullName = splitFullName(payload.fullName);
  const firstName = trimIfString(payload.firstName) || nameFromFullName.firstName;
  const lastName = trimIfString(payload.lastName) || nameFromFullName.lastName;

  const requestBody = {};
  const dateOfBirth = payload.dateOfBirth ?? payload.dob;
  const gender = normalizeGender(payload.gender);

  const addIfDefined = (key, value) => {
    if (value !== undefined && value !== null) {
      requestBody[key] = trimIfString(value);
    }
  };

  addIfDefined('firstName', firstName);
  addIfDefined('lastName', lastName);
  addIfDefined('dateOfBirth', dateOfBirth);
  addIfDefined('gender', gender);
  addIfDefined('email', payload.email?.toLowerCase());
  addIfDefined('phone', payload.phone);
  addIfDefined('address', payload.address);
  addIfDefined('city', payload.city);
  addIfDefined('state', payload.state);
  addIfDefined('country', payload.country);
  addIfDefined('postalCode', payload.postalCode);

  return requestBody;
};

const sortClients = (clients, sortBy, sortDirection) => {
  const direction = sortDirection === 'asc' ? 1 : -1;

  return [...clients].sort((a, b) => {
    if (sortBy === 'id' || sortBy === 'clientId') {
      const leftNumeric = Number(a[sortBy]);
      const rightNumeric = Number(b[sortBy]);

      if (Number.isFinite(leftNumeric) && Number.isFinite(rightNumeric)) {
        return (leftNumeric - rightNumeric) * direction;
      }
    }

    const left = String(a[sortBy] || '');
    const right = String(b[sortBy] || '');
    return left.localeCompare(right) * direction;
  });
};

const extractClientId = (responseValue) => {
  if (responseValue === null || responseValue === undefined) {
    return null;
  }

  if (typeof responseValue === 'number' || typeof responseValue === 'string') {
    return String(responseValue);
  }

  if (typeof responseValue === 'object') {
    if (responseValue.clientId !== undefined && responseValue.clientId !== null) {
      return String(responseValue.clientId);
    }

    if (responseValue.id !== undefined && responseValue.id !== null) {
      return String(responseValue.id);
    }
  }

  return null;
};

const getKnownClientIds = () => {
  if (typeof window === 'undefined') {
    return [];
  }

  try {
    const raw = localStorage.getItem(KNOWN_CLIENT_IDS_KEY);
    const parsed = JSON.parse(raw || '[]');
    return Array.isArray(parsed) ? parsed.map((value) => String(value)) : [];
  } catch {
    return [];
  }
};

const setKnownClientIds = (ids) => {
  if (typeof window === 'undefined') {
    return;
  }

  localStorage.setItem(KNOWN_CLIENT_IDS_KEY, JSON.stringify([...new Set(ids.map((value) => String(value)))]));
};

const rememberClientId = (clientId) => {
  if (!clientId) {
    return;
  }

  const known = getKnownClientIds();
  setKnownClientIds([String(clientId), ...known]);
};

const forgetClientId = (clientId) => {
  if (!clientId) {
    return;
  }

  const known = getKnownClientIds();
  setKnownClientIds(known.filter((value) => String(value) !== String(clientId)));
};

const fetchClientFromApi = async (clientId) => apiRequest(`${CLIENT_API_BASE_PATH}/${clientId}`);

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

const generateMockNric = () => {
  const digits = String(Math.floor(1000000 + Math.random() * 9000000));
  const suffix = String.fromCharCode(65 + Math.floor(Math.random() * 26));
  return `S${digits}${suffix}`;
};

const mapPayloadToMockClient = (payload) => {
  const fullName = buildFullName(payload);
  const nric = (payload.nric || generateMockNric()).toUpperCase();
  const dob = payload.dateOfBirth || payload.dob;
  const gender = normalizeGender(payload.gender) || 'prefer not to say';
  const firstName = payload.firstName || splitFullName(fullName).firstName;
  const lastName = payload.lastName || splitFullName(fullName).lastName;

  return {
    fullName,
    firstName,
    lastName,
    nric,
    email: String(payload.email || '').toLowerCase(),
    phone: payload.phone,
    address: payload.address,
    city: payload.city || '',
    state: payload.state || '',
    country: payload.country || '',
    postalCode: payload.postalCode || '',
    dob,
    dateOfBirth: dob,
    gender,
  };
};

const shouldIncludeClient = (client, normalizedSearch) => {
  if (!normalizedSearch) {
    return true;
  }

  return (
    String(client.fullName || '').toLowerCase().includes(normalizedSearch) ||
    String(client.email || '').toLowerCase().includes(normalizedSearch) ||
    String(client.nric || '').toLowerCase().includes(normalizedSearch) ||
    String(client.id || '').toLowerCase().includes(normalizedSearch)
  );
};

export const listClients = async ({ search = '', sortBy = 'createdAt', sortDirection = 'desc', viewer } = {}) => {
  const normalizedSearch = search.trim().toLowerCase();

  if (!USE_REAL_CLIENT_API && USE_MOCK) {
    await simulateLatency();

    let clients = mockState.clients;
    if (viewer?.role === ROLES.AGENT) {
      clients = clients.filter((item) => item.agentId === viewer.id);
    }

    const filtered = clients.filter((client) => shouldIncludeClient(client, normalizedSearch));

    return {
      items: sortClients(filtered, sortBy, sortDirection).map(toClientShape),
      total: filtered.length,
    };
  }

  const response = await apiRequest(CLIENT_API_BASE_PATH);
  const clients = Array.isArray(response) ? response.map(toUiClient) : [];
  setKnownClientIds(clients.map((client) => client.id));

  const filtered = clients.filter((client) => shouldIncludeClient(client, normalizedSearch));

  return {
    items: sortClients(filtered, sortBy, sortDirection),
    total: filtered.length,
  };
};

export const getClientById = async (clientId, viewer) => {
  if (!USE_REAL_CLIENT_API && USE_MOCK) {
    await simulateLatency(180, 320);

    const client = mockState.clients.find((item) => String(item.id) === String(clientId));
    assertClientAccess(client, viewer);

    return toClientShape(client);
  }

  const data = await fetchClientFromApi(clientId);
  const client = toUiClient(data);
  rememberClientId(client.id);
  return client;
};

export const createClient = async (payload, viewer) => {
  if (!USE_REAL_CLIENT_API && USE_MOCK) {
    await simulateLatency();

    const agentId = viewer?.role === ROLES.AGENT ? viewer.id : payload.agentId;
    if (!agentId) {
      throw createServiceError('Agent assignment is required.', 400);
    }

    const normalizedPayload = mapPayloadToMockClient(payload);
    const duplicateNric = mockState.clients.find((item) => item.nric === normalizedPayload.nric);
    if (duplicateNric) {
      throw createServiceError('Client with this NRIC already exists.', 409);
    }

    const client = {
      id: nextId('client'),
      agentId,
      fullName: normalizedPayload.fullName,
      firstName: normalizedPayload.firstName,
      lastName: normalizedPayload.lastName,
      nric: normalizedPayload.nric,
      email: normalizedPayload.email,
      phone: normalizedPayload.phone,
      address: normalizedPayload.address,
      city: normalizedPayload.city,
      state: normalizedPayload.state,
      country: normalizedPayload.country,
      postalCode: normalizedPayload.postalCode,
      dob: normalizedPayload.dob,
      dateOfBirth: normalizedPayload.dateOfBirth,
      gender: normalizedPayload.gender,
      verificationStatus: CLIENT_VERIFICATION_STATUS.NOT_VERIFIED,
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

  const requestBody = toApiPayload(payload);
  const created = await apiRequest(CLIENT_API_BASE_PATH, {
    method: 'POST',
    body: requestBody,
  });

  const clientId = extractClientId(created);
  if (!clientId) {
    throw createServiceError('Create client succeeded but response did not include clientId.', 500, created);
  }

  const data = await fetchClientFromApi(clientId);
  const client = toUiClient(data);
  rememberClientId(client.id);
  return client;
};

export const updateClient = async (clientId, payload, viewer) => {
  if (!USE_REAL_CLIENT_API && USE_MOCK) {
    await simulateLatency();

    const client = mockState.clients.find((item) => String(item.id) === String(clientId));
    assertClientAccess(client, viewer);

    const normalizedPayload = mapPayloadToMockClient({ ...client, ...payload });
    Object.assign(client, {
      fullName: normalizedPayload.fullName,
      firstName: normalizedPayload.firstName,
      lastName: normalizedPayload.lastName,
      nric: normalizedPayload.nric,
      email: normalizedPayload.email,
      phone: normalizedPayload.phone,
      address: normalizedPayload.address,
      city: normalizedPayload.city,
      state: normalizedPayload.state,
      country: normalizedPayload.country,
      postalCode: normalizedPayload.postalCode,
      dob: normalizedPayload.dob,
      dateOfBirth: normalizedPayload.dateOfBirth,
      gender: normalizedPayload.gender,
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

  const requestBody = toApiPayload(payload);
  await apiRequest(`${CLIENT_API_BASE_PATH}/${clientId}`, {
    method: 'PATCH',
    body: requestBody,
  });

  const data = await fetchClientFromApi(clientId);
  const client = toUiClient(data);
  rememberClientId(client.id);
  return client;
};

export const sendClientVerificationEmail = async (clientId, viewer) => {
  if (!USE_REAL_CLIENT_API && USE_MOCK) {
    await simulateLatency();

    const client = mockState.clients.find((item) => String(item.id) === String(clientId));
    assertClientAccess(client, viewer);

    if (client.verificationStatus === CLIENT_VERIFICATION_STATUS.NOT_VERIFIED) {
      client.verificationStatus = CLIENT_VERIFICATION_STATUS.PENDING;
      client.updatedAt = new Date().toISOString();
      addLog({
        clientId,
        action: 'client_verification_email_sent',
        message: `Verification email sent to ${client.email || 'client email address'}.`,
        actorId: viewer?.id || null,
      });
    }

    return toClientShape(client);
  }

  // TODO: Call the email-service endpoint to send verification email by client ID.
  // Example placeholder:
  // await apiRequest(`/api/v1/email/verification`, {
  //   method: 'POST',
  //   body: { clientId },
  // });

  const updated = await apiRequest(`${CLIENT_API_BASE_PATH}/${clientId}/verify`, {
    method: 'PATCH',
    body: { verificationStatus: 'PENDING' },
  });

  const client = toUiClient(updated);
  rememberClientId(client.id);
  return client;
};

export const verifyClient = async (clientId, payload, viewer) => {
  const requestedStatus = toApiVerificationStatus(payload?.verificationStatus || payload?.status || 'VERIFIED');
  if (!requestedStatus) {
    throw createServiceError('verificationStatus must be VERIFIED or REJECTED.', 400);
  }

  if (!USE_REAL_CLIENT_API && USE_MOCK) {
    await simulateLatency();

    const client = mockState.clients.find((item) => String(item.id) === String(clientId));
    assertClientAccess(client, viewer);

    client.verificationStatus = toUiVerificationStatus(requestedStatus);
    client.updatedAt = new Date().toISOString();

    addLog({
      clientId,
      action: requestedStatus === 'VERIFIED' ? 'client_verified' : 'client_rejected',
      message:
        requestedStatus === 'VERIFIED'
          ? `Client verified with docs: ${payload?.documentName || 'nric-front.jpg'}`
          : `Client rejected with docs: ${payload?.documentName || 'nric-front.jpg'}`,
      actorId: viewer?.id || null,
    });

    return toClientShape(client);
  }

  const updated = await apiRequest(`${CLIENT_API_BASE_PATH}/${clientId}/verify`, {
    method: 'PATCH',
    body: { verificationStatus: requestedStatus },
  });

  const client = toUiClient(updated);
  rememberClientId(client.id);
  return client;
};

export const deleteClient = async (clientId, viewer) => {
  if (!USE_REAL_CLIENT_API && USE_MOCK) {
    await simulateLatency();

    const client = mockState.clients.find((item) => String(item.id) === String(clientId));
    assertClientAccess(client, viewer);

    mockState.clients = mockState.clients.filter((item) => String(item.id) !== String(clientId));

    const accountIds = mockState.accounts
      .filter((account) => String(account.clientId) === String(clientId))
      .map((item) => item.id);
    mockState.accounts = mockState.accounts.filter((account) => String(account.clientId) !== String(clientId));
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

  const response = await apiRequest(`${CLIENT_API_BASE_PATH}/${clientId}`, {
    method: 'DELETE',
  });

  forgetClientId(clientId);
  return { success: Boolean(response?.deleted ?? true), deleted: Boolean(response?.deleted ?? true) };
};

export const getClientActivity = async (clientId, viewer) => {
  if (!USE_REAL_CLIENT_API && USE_MOCK) {
    await simulateLatency(120, 240);

    const client = mockState.clients.find((item) => String(item.id) === String(clientId));
    assertClientAccess(client, viewer);

    return mockState.logs.filter((item) => String(item.clientId) === String(clientId)).map(clone);
  }

  const response = await apiRequest(`/api/v1/clients/${clientId}/activity?limit=50`);
  const items = Array.isArray(response?.items) ? response.items : [];
  return items.map((row) => ({
    timestamp: row.timestamp,
    action: row.operation,
    message: row.summary,
    actorId: row.agentId,
  }));
};

export const getClientSummary = async (viewer) => {
  if (!USE_REAL_CLIENT_API && USE_MOCK) {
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

  const { items } = await listClients({ viewer });
  return {
    totalClients: items.length,
    pendingVerificationCount: items.filter(
      (item) => item.verificationStatus === CLIENT_VERIFICATION_STATUS.PENDING
    ).length,
  };
};

export const getRecentAgentActivities = async ({ viewer, limit = 12 } = {}) => {
  if (!USE_REAL_CLIENT_API && USE_MOCK) {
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

  const response = await apiRequest(`/api/v1/logs/recent?limit=${encodeURIComponent(limit)}`);
  return {
    items: Array.isArray(response?.items) ? response.items : [],
    total: Number.isFinite(response?.total) ? response.total : (Array.isArray(response?.items) ? response.items.length : 0),
  };
};

export const gdprDeleteClient = async (clientId, viewer) => {
  if (!USE_REAL_CLIENT_API && USE_MOCK) {
    return deleteClient(clientId, viewer);
  }

  await apiRequest(`${CLIENT_API_BASE_PATH}/${clientId}/gdpr`, { method: 'DELETE' });
  forgetClientId(clientId);
  return { success: true };
};

export const exportClientData = async (clientId) => {
  if (!USE_REAL_CLIENT_API && USE_MOCK) {
    await simulateLatency();
    return;
  }

  await apiDownload(
    `${CLIENT_API_BASE_PATH}/${clientId}/export`,
    `client-${clientId}-data.zip`
  );
};
