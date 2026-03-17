import {
  COGNITO_AUDIENCE,
  COGNITO_ISSUER,
  DEV_TOKEN_ENDPOINT,
  USE_COGNITO_AUTH,
  USE_CLIENT_API,
  USE_MOCK,
} from '../config/env';
import { ROLES } from '../config/roles';
import { apiRequest, createServiceError } from './apiClient';
import {
  completeCognitoLogin as completeCognitoLoginInternal,
  logoutFromCognito,
  startCognitoLogin,
} from './cognitoAuthService';
import { mockState, sanitizeUser, simulateLatency } from './mockStore';

const buildToken = (userId) => `mock-token-${userId}-${Date.now()}`;
const mapRoleToGroups = (role) => (role === ROLES.AGENT ? 'AGENT' : 'ADMIN');

const getDevClientApiToken = async (user) => {
  const endpointBase = DEV_TOKEN_ENDPOINT.startsWith('http')
    ? DEV_TOKEN_ENDPOINT
    : `${window.location.origin}${DEV_TOKEN_ENDPOINT}`;

  const params = new URLSearchParams({
    user: user.id,
    groups: mapRoleToGroups(user.role),
    issuer: COGNITO_ISSUER,
    aud: COGNITO_AUDIENCE,
  });

  const tokenResponse = await apiRequest(`${endpointBase}?${params.toString()}`, {
    method: 'GET',
    skipAuth: true,
  });

  if (!tokenResponse?.access_token) {
    throw createServiceError('Failed to acquire a client-service JWT from cognito simulator.', 500);
  }

  return tokenResponse.access_token;
};

export const login = async ({ email, password } = {}) => {
  if (USE_COGNITO_AUTH) {
    await startCognitoLogin();
    return null;
  }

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
    const sanitizedUser = sanitizeUser(user);
    const token = USE_CLIENT_API
      ? await getDevClientApiToken(sanitizedUser)
      : buildToken(user.id);

    return {
      token,
      user: sanitizedUser,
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

export const completeCognitoLogin = async ({ code, state }) => {
  if (!USE_COGNITO_AUTH) {
    throw createServiceError('Cognito auth is not enabled.', 400);
  }

  return completeCognitoLoginInternal({ code, state });
};

export const logout = async () => {
  if (USE_COGNITO_AUTH) {
    logoutFromCognito();
    return { success: true };
  }

  if (USE_MOCK) {
    await simulateLatency(120, 220);
    return { success: true };
  }

  return { success: true };
};
