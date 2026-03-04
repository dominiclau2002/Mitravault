import { USE_MOCK } from '../config/env';
import { ROLES } from '../config/roles';
import { apiRequest, createServiceError } from './apiClient';
import { mockState, sanitizeUser, simulateLatency } from './mockStore';

const sortByCreatedAtDesc = (items) =>
  [...items].sort((a, b) => new Date(b.createdAt).getTime() - new Date(a.createdAt).getTime());

export const listUsers = async ({ search = '', status = 'all', role = 'all' } = {}) => {
  if (USE_MOCK) {
    await simulateLatency();

    const normalizedSearch = search.trim().toLowerCase();

    const filtered = sortByCreatedAtDesc(mockState.users)
      .filter((user) => {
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
          ![
            user.id,
            user.firstName,
            user.lastName,
            user.email,
          ]
            .filter(Boolean)
            .some((value) => String(value).toLowerCase().includes(normalizedSearch))
        ) {
          return false;
        }

        return true;
      })
      .map((user) => sanitizeUser(user));

    return { items: filtered, total: filtered.length };
  }

  return apiRequest('/api/users');
};

export const getRecentUserActivities = async ({ limit = 6 } = {}) => {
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

  // TODO(admin-api): Replace placeholder with backend activity endpoint once available.
  return { items: [], total: 0 };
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

  const users = await apiRequest('/api/users');

  return {
    totalUsers: users.length,
    activeAgents: users.filter((item) => item.role === 'agent' && item.isActive).length,
    disabledUsers: users.filter((item) => !item.isActive).length,
  };
};

export const createUser = async ({ id, firstName, lastName, email, role, password }) => {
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

  return apiRequest('/api/users', {
    method: 'POST',
    body: { id, firstName, lastName, email, role, password },
  });
};

export const updateUser = async (id, payload) => {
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

  return apiRequest(`/api/users/${id}`, {
    method: 'PUT',
    body: payload,
  });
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

  return apiRequest(`/api/users/${id}/disable`, {
    method: 'POST',
  });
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

  // TODO(admin-api): Replace once /api/users/:id/enable is available in backend.
  throw createServiceError('Enable user is not implemented yet.', 501);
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

  return apiRequest('/api/users/reset-password', {
    method: 'POST',
    body: { userId: id, newPassword },
  });
};
