import { USE_MOCK } from '../config/env';
import { ROLES } from '../config/roles';
import { apiRequest, createServiceError } from './apiClient';
import { mockState, sanitizeUser, simulateLatency } from './mockStore';

const sortByCreatedAtDesc = (items) =>
  [...items].sort((a, b) => new Date(b.createdAt).getTime() - new Date(a.createdAt).getTime());

const API_TO_UI_ROLE = {
  ROOT_ADMIN: ROLES.ROOT,
  ADMIN: ROLES.ADMIN,
  AGENT: ROLES.AGENT,
};

const UI_TO_API_ROLE = {
  [ROLES.ROOT]: 'ROOT_ADMIN',
  [ROLES.ADMIN]: 'ADMIN',
  [ROLES.AGENT]: 'AGENT',
};

const mapApiUserToUi = (user) => ({
  id: user.userId,
  firstName: user.firstName,
  lastName: user.lastName,
  email: user.email,
  role: API_TO_UI_ROLE[user.role] || ROLES.AGENT,
  isActive: user.status === 'ACTIVE',
  createdAt: user.createdAt,
  updatedAt: user.updatedAt,
  lastLoginAt: null,
  tempPassword: user.tempPassword || null,
});

const filterUsers = (users, { search = '', status = 'all', role = 'all' } = {}) => {
  const normalizedSearch = search.trim().toLowerCase();

  return sortByCreatedAtDesc(users).filter((user) => {
    if (role !== 'all' && user.role !== role) {
      return false;
    }

    if (status === 'active' && !user.isActive) {
      return false;
    }

    if (status === 'disabled' && user.isActive) {
      return false;
    }

    if (
      normalizedSearch &&
      ![user.id, user.firstName, user.lastName, user.email]
        .filter(Boolean)
        .some((value) => String(value).toLowerCase().includes(normalizedSearch))
    ) {
      return false;
    }

    return true;
  });
};

export const listUsers = async ({ search = '', status = 'all', role = 'all' } = {}) => {
  if (USE_MOCK) {
    await simulateLatency();

    const filtered = filterUsers(mockState.users.map((user) => sanitizeUser(user)), {
      search,
      status,
      role,
    });

    return { items: filtered, total: filtered.length };
  }

  const data = await apiRequest('/api/v1/users');
  const normalizedUsers = Array.isArray(data) ? data.map(mapApiUserToUi) : [];
  const filtered = filterUsers(normalizedUsers, { search, status, role });
  return { items: filtered, total: filtered.length };
};

export const getRecentUserActivities = async ({ limit = 100 } = {}) => {
  if (USE_MOCK) {
    await simulateLatency(160, 320);

    const activities = mockState.users
      .flatMap((user) => [
        {
          id: `user-created-${user.id}`,
          timestamp: user.createdAt,
          message: `${user.email} account was created`,
        },
        user.lastLoginAt
          ? {
              id: `user-login-${user.id}`,
              timestamp: user.lastLoginAt,
              message: `${user.email} signed in`,
            }
          : null,
      ])
      .filter(Boolean)
      .sort((a, b) => new Date(b.timestamp).getTime() - new Date(a.timestamp).getTime())
      .slice(0, limit);

    return { items: activities, total: activities.length };
  }

  const response = await apiRequest(`/api/v1/logs/recent?limit=${encodeURIComponent(limit)}`);
  return {
    items: Array.isArray(response?.items) ? response.items : [],
    total: Number.isFinite(response?.total) ? response.total : (Array.isArray(response?.items) ? response.items.length : 0),
  };
};

export const getUserSummary = async () => {
  if (USE_MOCK) {
    await simulateLatency(180, 350);
    const totalUsers = mockState.users.length;
    const activeAgents = mockState.users.filter((item) => item.role === 'agent' && item.isActive).length;
    const disabledUsers = mockState.users.filter((item) => !item.isActive).length;

    return {
      totalUsers,
      activeAgents,
      disabledUsers,
    };
  }

  try {
    const users = await apiRequest('/api/v1/users');
    const mappedUsers = Array.isArray(users) ? users.map(mapApiUserToUi) : [];

    return {
      totalUsers: mappedUsers.length,
      activeAgents: mappedUsers.filter((item) => item.role === ROLES.AGENT && item.isActive).length,
      disabledUsers: mappedUsers.filter((item) => !item.isActive).length,
    };
  } catch {
    // Local dev often runs without the user-service; keep the dashboard usable.
    return { totalUsers: 0, activeAgents: 0, disabledUsers: 0 };
  }
};

export const createUser = async ({ firstName, lastName, email, role }) => {
  if (USE_MOCK) {
    await simulateLatency();

    const rawId = String(id || '').trim();
    const numericId = rawId ? String(Number.parseInt(rawId, 10)) : '';
    const normalizedId = numericId ? `u-${numericId}` : '';
    const normalizedFirstName = String(firstName || '').trim();
    const normalizedLastName = String(lastName || '').trim();
    const normalizedEmail = String(email || '').trim().toLowerCase();
    const duplicateId = mockState.users.find((user) => user.id === normalizedId);
    const duplicate = mockState.users.find((user) => user.email.toLowerCase() === normalizedEmail);

    if (!normalizedId) {
      throw createServiceError('User ID is required.', 400);
    }

    if (!/^\d+$/.test(rawId)) {
      throw createServiceError('User ID must be an integer.', 400);
    }

    if (!normalizedFirstName) {
      throw createServiceError('First name is required.', 400);
    }

    if (!normalizedLastName) {
      throw createServiceError('Last name is required.', 400);
    }

    if (duplicateId) {
      throw createServiceError('A user with this ID already exists.', 409);
    }

    if (duplicate) {
      throw createServiceError('A user with this email already exists.', 409);
    }

    if (role === ROLES.ROOT) {
      throw createServiceError('Root role is reserved for the system root user.', 400);
    }

    const user = {
      id: normalizedId,
      firstName: normalizedFirstName,
      lastName: normalizedLastName,
      email: normalizedEmail,
      role,
      isActive: true,
      isRoot: false,
      password: password || `Temp${Math.floor(Math.random() * 9000 + 1000)}!`,
      createdAt: new Date().toISOString(),
      lastLoginAt: null,
    };

    mockState.users.unshift(user);

    return sanitizeUser(user);
  }

  const data = await apiRequest('/api/v1/users', {
    method: 'POST',
    body: {
      firstName,
      lastName,
      email,
      role: UI_TO_API_ROLE[role],
    },
  });

  return mapApiUserToUi(data);
};

export const updateUser = async (id, payload, callerRole) => {
  if (USE_MOCK) {
    await simulateLatency();

    const user = mockState.users.find((item) => item.id === id);

    if (!user) {
      throw createServiceError('User not found.', 404);
    }

    if (payload.email) {
      const normalizedEmail = payload.email.trim().toLowerCase();
      const duplicate = mockState.users.find(
        (item) => item.id !== id && item.email.toLowerCase() === normalizedEmail
      );
      if (duplicate) {
        throw createServiceError('A user with this email already exists.', 409);
      }
      user.email = normalizedEmail;
    }

    if (payload.firstName) {
      user.firstName = payload.firstName.trim();
    }

    if (payload.lastName) {
      user.lastName = payload.lastName.trim();
    }

    if (payload.role) {
      if (user.isRoot && payload.role !== ROLES.ROOT) {
        throw createServiceError('Root user role cannot be changed.', 400);
      }

      if (!user.isRoot && payload.role === ROLES.ROOT) {
        throw createServiceError('Root role is reserved for the system root user.', 400);
      }

      user.role = payload.role;
    }

    return sanitizeUser(user);
  }

  const updates = {};

  if (payload.firstName) {
    updates.firstName = payload.firstName.trim();
  }

  if (payload.lastName) {
    updates.lastName = payload.lastName.trim();
  }

  if (Object.keys(updates).length > 0) {
    await apiRequest(`/api/v1/users/${id}`, {
      method: 'PUT',
      body: updates,
    });
  }

  if (payload.role && callerRole === ROLES.ROOT) {
    await apiRequest(`/api/v1/users/${id}/role`, {
      method: 'PUT',
      body: { role: UI_TO_API_ROLE[payload.role] },
    });
  }

  const updated = await apiRequest(`/api/v1/users/${id}`);
  return mapApiUserToUi(updated);
};

export const disableUser = async (id) => {
  if (USE_MOCK) {
    await simulateLatency();

    const user = mockState.users.find((item) => item.id === id);

    if (!user) {
      throw createServiceError('User not found.', 404);
    }

    if (user.isRoot) {
      throw createServiceError('Root user cannot be disabled.', 400);
    }

    user.isActive = false;

    return sanitizeUser(user);
  }

  const data = await apiRequest(`/api/v1/users/${id}/disable`, {
    method: 'PUT',
  });

  return mapApiUserToUi(data);
};

export const enableUser = async (id) => {
  if (USE_MOCK) {
    await simulateLatency();

    const user = mockState.users.find((item) => item.id === id);

    if (!user) {
      throw createServiceError('User not found.', 404);
    }

    user.isActive = true;

    return sanitizeUser(user);
  }

  const data = await apiRequest(`/api/v1/users/${id}/enable`, {
    method: 'PUT',
  });

  return mapApiUserToUi(data);
};

export const deleteUser = async (id) => {
  if (USE_MOCK) {
    await simulateLatency();

    const index = mockState.users.findIndex((item) => item.id === id);

    if (index === -1) {
      throw createServiceError('User not found.', 404);
    }

    if (mockState.users[index].isRoot) {
      throw createServiceError('Root user cannot be deleted.', 400);
    }

    mockState.users.splice(index, 1);
    return;
  }

  await apiRequest(`/api/v1/users/${id}`, { method: 'DELETE' });
};

export const resetPassword = async (id, newPassword) => {
  if (USE_MOCK) {
    await simulateLatency();

    const user = mockState.users.find((item) => item.id === id);

    if (!user) {
      throw createServiceError('User not found.', 404);
    }

    const generatedPassword = newPassword || `Temp${Math.floor(Math.random() * 9000 + 1000)}!`;
    user.password = generatedPassword;

    return {
      userId: user.id,
      temporaryPassword: generatedPassword,
      message: 'Password reset successfully.',
    };
  }

  // Cognito mode: triggers AdminResetUserPassword — Cognito sends a reset email to the user.
  await apiRequest(`/api/v1/users/${id}/reset-password`, { method: 'POST' });
  return { message: 'Password reset email sent.' };
};
