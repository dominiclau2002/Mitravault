import { CLIENT_VERIFICATION_STATUS } from '../utils/constants';
import { ROLES } from '../config/roles';

const now = Date.now();

const createIso = (offsetMs = 0) => new Date(now + offsetMs).toISOString();

const createTransaction = (id, accountId, hoursAgo, type, amount, description, counterparty, status) => ({
  id,
  accountId,
  timestamp: new Date(Date.now() - hoursAgo * 60 * 60 * 1000).toISOString(),
  type,
  amount,
  currency: 'SGD',
  description,
  counterparty,
  status,
});

export const mockState = {
  users: [
    {
      id: 'u-1',
      firstName: 'Root',
      lastName: 'User',
      email: 'admin@crm.com',
      role: ROLES.ROOT,
      isActive: true,
      isRoot: true,
      password: 'Admin@1234',
      createdAt: createIso(-60 * 24 * 60 * 60 * 1000),
      lastLoginAt: createIso(-3 * 60 * 60 * 1000),
    },
    {
      id: 'u-2',
      firstName: 'Agent',
      lastName: 'One',
      email: 'agent1@crm.com',
      role: ROLES.AGENT,
      isActive: true,
      isRoot: false,
      password: 'Agent@1234',
      createdAt: createIso(-45 * 24 * 60 * 60 * 1000),
      lastLoginAt: createIso(-5 * 60 * 60 * 1000),
    },
    {
      id: 'u-3',
      firstName: 'Agent',
      lastName: 'Two',
      email: 'agent2@crm.com',
      role: ROLES.AGENT,
      isActive: false,
      isRoot: false,
      password: 'Agent2@1234',
      createdAt: createIso(-40 * 24 * 60 * 60 * 1000),
      lastLoginAt: createIso(-15 * 24 * 60 * 60 * 1000),
    },
  ],
  clients: [
    {
      id: 'c-1',
      agentId: 'u-2',
      fullName: 'Amelia Tan',
      nric: 'S1234567A',
      email: 'amelia.tan@example.com',
      phone: '+65 9123 4567',
      address: '10 Marina Blvd, Singapore',
      dob: '1990-02-12',
      verificationStatus: CLIENT_VERIFICATION_STATUS.VERIFIED,
      createdAt: createIso(-20 * 24 * 60 * 60 * 1000),
      updatedAt: createIso(-4 * 24 * 60 * 60 * 1000),
    },
    {
      id: 'c-2',
      agentId: 'u-2',
      fullName: 'Darren Lim',
      nric: 'S7654321B',
      email: 'darren.lim@example.com',
      phone: '+65 9345 2781',
      address: '88 Tanjong Pagar Rd, Singapore',
      dob: '1985-10-02',
      verificationStatus: CLIENT_VERIFICATION_STATUS.PENDING,
      createdAt: createIso(-11 * 24 * 60 * 60 * 1000),
      updatedAt: createIso(-2 * 24 * 60 * 60 * 1000),
    },
    {
      id: 'c-3',
      agentId: 'u-3',
      fullName: 'Nora Ibrahim',
      nric: 'S1928374C',
      email: 'nora.ibrahim@example.com',
      phone: '+65 9777 9911',
      address: '5 Changi Business Park, Singapore',
      dob: '1993-07-19',
      verificationStatus: CLIENT_VERIFICATION_STATUS.PENDING,
      createdAt: createIso(-15 * 24 * 60 * 60 * 1000),
      updatedAt: createIso(-7 * 24 * 60 * 60 * 1000),
    },
  ],
  accounts: [
    {
      id: 'a-1',
      clientId: 'c-1',
      type: 'SAVINGS',
      currency: 'SGD',
      status: 'open',
      openedAt: createIso(-18 * 24 * 60 * 60 * 1000),
      balance: 18423.45,
    },
    {
      id: 'a-2',
      clientId: 'c-1',
      type: 'CURRENT',
      currency: 'SGD',
      status: 'open',
      openedAt: createIso(-10 * 24 * 60 * 60 * 1000),
      balance: 8420.0,
    },
    {
      id: 'a-3',
      clientId: 'c-2',
      type: 'SAVINGS',
      currency: 'SGD',
      status: 'open',
      openedAt: createIso(-10 * 24 * 60 * 60 * 1000),
      balance: 1240.68,
    },
  ],
  transactions: [
    createTransaction('t-1', 'a-1', 4, 'CREDIT', 5000, 'Salary Credit', 'Acme Pte Ltd', 'POSTED'),
    createTransaction('t-2', 'a-1', 8, 'DEBIT', 150.5, 'ATM Withdrawal', 'DBS ATM', 'POSTED'),
    createTransaction('t-3', 'a-2', 24, 'TRANSFER', 320.0, 'Fund Transfer', 'Utility Board', 'POSTED'),
    createTransaction('t-4', 'a-3', 30, 'DEBIT', 75.0, 'Card Purchase', 'Grocery Hub', 'POSTED'),
    createTransaction('t-5', 'a-3', 60, 'CREDIT', 2100.0, 'Incoming Transfer', 'Client Refund', 'PENDING'),
  ],
  logs: [
    {
      id: 'l-1',
      clientId: 'c-1',
      timestamp: createIso(-18 * 24 * 60 * 60 * 1000),
      action: 'client_created',
      message: 'Client profile created by agent1@crm.com',
      actorId: 'u-2',
    },
    {
      id: 'l-2',
      clientId: 'c-1',
      timestamp: createIso(-17 * 24 * 60 * 60 * 1000),
      action: 'client_verified',
      message: 'Client identity verified against NRIC document',
      actorId: 'u-2',
    },
    {
      id: 'l-3',
      clientId: 'c-2',
      timestamp: createIso(-10 * 24 * 60 * 60 * 1000),
      action: 'client_created',
      message: 'Client profile created by agent1@crm.com',
      actorId: 'u-2',
    },
  ],
};

const idCounters = {
  user: 4,
  client: 4,
  account: 4,
  transaction: 6,
  log: 4,
};

export const clone = (value) => JSON.parse(JSON.stringify(value));

export const nextId = (entity) => {
  const value = idCounters[entity] || 1;
  idCounters[entity] = value + 1;

  const prefixMap = {
    user: 'u',
    client: 'c',
    account: 'a',
    transaction: 't',
    log: 'l',
  };

  return `${prefixMap[entity] || 'id'}-${value}`;
};

export const simulateLatency = async (min = 200, max = 600) => {
  const duration = Math.floor(Math.random() * (max - min + 1)) + min;
  await new Promise((resolve) => setTimeout(resolve, duration));
};

export const addLog = ({ clientId, action, message, actorId, accountId }) => {
  mockState.logs.unshift({
    id: nextId('log'),
    clientId,
    accountId: accountId || null,
    action,
    message,
    actorId,
    timestamp: new Date().toISOString(),
  });
};

export const sanitizeUser = (user) => {
  if (!user) {
    return null;
  }

  const sanitized = clone(user);
  delete sanitized.password;
  delete sanitized.isRoot;
  return sanitized;
};

