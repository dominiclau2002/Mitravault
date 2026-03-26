import { ROLES } from '../config/roles';

export const APP_NAME = 'Scrooge Global Bank';

export const USER_STATUS = {
  ACTIVE: 'active',
  DISABLED: 'disabled',
};

export const CLIENT_VERIFICATION_STATUS = {
  NOT_VERIFIED: 'not_verified',
  PENDING: 'pending',
  VERIFIED: 'verified',
  REJECTED: 'rejected',
};

export const ACCOUNT_STATUS = {
  OPEN: 'open',
  CLOSED: 'closed',
};

export const ACCOUNT_TYPES = ['SAVINGS', 'CURRENT', 'FIXED_DEPOSIT'];
export const CURRENCIES = ['SGD', 'USD', 'EUR'];

export const TRANSACTION_TYPES = ['DEBIT', 'CREDIT', 'TRANSFER'];
export const TRANSACTION_STATUS = ['POSTED', 'PENDING', 'REVERSED'];

export const DEFAULT_PAGE_SIZE = 10;

export const ADMIN_NAV_ITEMS = [
  { label: 'Dashboard', path: '/admin', end: true },
  { label: 'Users', path: '/admin/users' },
  { label: 'Transactions', path: '/admin/transactions' },
  { label: 'Settings', path: '/admin/settings' },
  { label: 'My Profile', path: '/admin/profile' },
];

export const NAV_ITEMS = {
  [ROLES.AGENT]: [
    { label: 'Dashboard', path: '/agent', end: true },
    { label: 'Manage Clients', path: '/agent/clients' },
    { label: 'Transactions', path: '/transactions' },
    { label: 'My Profile', path: '/profile' },
  ],
};

export const PASSWORD_MIN_LENGTH = 8;
