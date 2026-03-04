import { USE_MOCK } from '../config/env';
import { apiRequest, createServiceError } from './apiClient';
import { mockState, sanitizeUser, simulateLatency } from './mockStore';

const buildToken = (userId) => `mock-token-${userId}-${Date.now()}`;

export const login = async ({ email, password }) => {
  if (USE_MOCK) {
    await simulateLatency();

    const normalizedEmail = String(email || '').trim().toLowerCase();
    const user = mockState.users.find((entry) => entry.email.toLowerCase() === normalizedEmail);

    if (!user || user.password !== password) {
      throw createServiceError('Invalid email or password.', 401);
    }

    if (!user.isActive) {
      throw createServiceError('User account is disabled.', 403);
    }

    user.lastLoginAt = new Date().toISOString();

    return {
      token: buildToken(user.id),
      user: sanitizeUser(user),
    };
  }

  try {
    const data = await apiRequest('/api/auth', {
      method: 'POST',
      body: { email, password },
      skipAuth: true,
    });

    return {
      token: data.token,
      user: data.user,
    };
  } catch (primaryError) {
    if (primaryError.status && primaryError.status !== 404) {
      throw primaryError;
    }

    const fallback = await apiRequest('/api/users/authenticate', {
      method: 'POST',
      body: { email, password },
      skipAuth: true,
    });

    return {
      token: fallback.token,
      user: fallback.user,
    };
  }
};

export const logout = async () => {
  if (USE_MOCK) {
    await simulateLatency(120, 220);
    return { success: true };
  }

  return { success: true };
};
