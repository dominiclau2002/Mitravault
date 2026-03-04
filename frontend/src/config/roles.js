export const ROLES = {
  ROOT: 'root',
  ADMIN: 'admin',
  AGENT: 'agent',
};

export const ROLE_LABELS = {
  [ROLES.ROOT]: 'Root',
  [ROLES.ADMIN]: 'Admin',
  [ROLES.AGENT]: 'Agent',
};

export const DASHBOARD_PATHS = {
  [ROLES.ROOT]: '/admin',
  [ROLES.ADMIN]: '/admin',
  [ROLES.AGENT]: '/agent',
};

export const ALLOWED_CLIENT_ROLES = [ROLES.ROOT, ROLES.ADMIN, ROLES.AGENT];
