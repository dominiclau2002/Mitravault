import {
  COGNITO_CLIENT_ID,
  COGNITO_DOMAIN,
  COGNITO_LOGOUT_URI,
  COGNITO_REDIRECT_URI,
  COGNITO_SCOPE,
} from '../config/env';
import { ROLES } from '../config/roles';
import { createServiceError } from './apiClient';

const PKCE_STORAGE_KEY = 'crm_cognito_pkce';
const STATE_STORAGE_KEY = 'crm_cognito_state';

const toBase64Url = (bytes) => {
  let binary = '';
  bytes.forEach((value) => {
    binary += String.fromCharCode(value);
  });

  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
};

const fromBase64Url = (value) => {
  const normalized = value.replace(/-/g, '+').replace(/_/g, '/');
  const padded = normalized.padEnd(normalized.length + ((4 - (normalized.length % 4 || 4)) % 4), '=');
  return atob(padded);
};

const randomBase64Url = (size = 32) => {
  const bytes = new Uint8Array(size);
  window.crypto.getRandomValues(bytes);
  return toBase64Url(bytes);
};

const sha256Base64Url = async (value) => {
  const digest = await window.crypto.subtle.digest('SHA-256', new TextEncoder().encode(value));
  return toBase64Url(new Uint8Array(digest));
};

const mapCognitoGroupToRole = (group) => {
  const normalizedGroup = String(group || '').trim().toUpperCase();

  if (normalizedGroup === 'ROOT_ADMIN') {
    return ROLES.ROOT;
  }

  if (normalizedGroup === 'AGENT') {
    return ROLES.AGENT;
  }

  if (normalizedGroup === 'ADMIN') {
    return ROLES.ADMIN;
  }

  return null;
};

const extractGroups = (payload) => {
  const groups = payload?.['cognito:groups'];

  if (Array.isArray(groups)) {
    return groups.map((value) => String(value).trim()).filter(Boolean);
  }

  if (typeof groups === 'string') {
    return groups
      .split(',')
      .map((value) => value.trim())
      .filter(Boolean);
  }

  return [];
};

export const decodeJwtPayload = (token) => {
  try {
    const parts = String(token || '').split('.');
    if (parts.length < 2) {
      return null;
    }

    const json = fromBase64Url(parts[1]);
    return JSON.parse(json);
  } catch {
    return null;
  }
};

export const getCognitoUserFromTokens = ({ accessToken, idToken }) => {
  const accessPayload = decodeJwtPayload(accessToken);
  const idPayload = decodeJwtPayload(idToken);
  const groups = extractGroups(accessPayload).length
    ? extractGroups(accessPayload)
    : extractGroups(idPayload);
  const role = groups.map(mapCognitoGroupToRole).find(Boolean) || ROLES.AGENT;
  const id = accessPayload?.sub || idPayload?.sub;

  if (!id) {
    throw createServiceError('Cognito token is missing sub claim.', 401);
  }

  console.info('[Auth] Cognito role resolved', {
    groups,
    resolvedRole: role,
    subject: id,
  });

  return {
    id,
    role,
    email: idPayload?.email || accessPayload?.email || '',
    name: idPayload?.name || idPayload?.email || accessPayload?.username || id,
    isActive: true,
    lastLoginAt: new Date().toISOString(),
  };
};

export const startCognitoLogin = async () => {
  const state = randomBase64Url(24);
  const codeVerifier = randomBase64Url(64);
  const codeChallenge = await sha256Base64Url(codeVerifier);

  sessionStorage.setItem(STATE_STORAGE_KEY, state);
  sessionStorage.setItem(PKCE_STORAGE_KEY, codeVerifier);

  const authUrl = new URL('/oauth2/authorize', COGNITO_DOMAIN);
  authUrl.searchParams.set('response_type', 'code');
  authUrl.searchParams.set('client_id', COGNITO_CLIENT_ID);
  authUrl.searchParams.set('redirect_uri', COGNITO_REDIRECT_URI);
  authUrl.searchParams.set('scope', COGNITO_SCOPE);
  authUrl.searchParams.set('state', state);
  authUrl.searchParams.set('code_challenge_method', 'S256');
  authUrl.searchParams.set('code_challenge', codeChallenge);

  window.location.assign(authUrl.toString());
};

export const completeCognitoLogin = async ({ code, state }) => {
  const expectedState = sessionStorage.getItem(STATE_STORAGE_KEY);
  const codeVerifier = sessionStorage.getItem(PKCE_STORAGE_KEY);

  if (!expectedState || !state || state !== expectedState) {
    sessionStorage.removeItem(STATE_STORAGE_KEY);
    sessionStorage.removeItem(PKCE_STORAGE_KEY);
    throw createServiceError('Invalid OAuth state.', 401);
  }

  if (!codeVerifier) {
    sessionStorage.removeItem(STATE_STORAGE_KEY);
    sessionStorage.removeItem(PKCE_STORAGE_KEY);
    throw createServiceError('Missing PKCE verifier.', 401);
  }

  try {
    const tokenUrl = new URL('/oauth2/token', COGNITO_DOMAIN);
    const body = new URLSearchParams({
      grant_type: 'authorization_code',
      client_id: COGNITO_CLIENT_ID,
      code,
      redirect_uri: COGNITO_REDIRECT_URI,
      code_verifier: codeVerifier,
    });

    const response = await fetch(tokenUrl.toString(), {
      method: 'POST',
      headers: {
        'Content-Type': 'application/x-www-form-urlencoded',
      },
      body: body.toString(),
    });

    const tokenResponse = await response.json().catch(() => ({}));
    if (!response.ok || !tokenResponse?.access_token) {
      throw createServiceError(tokenResponse?.error_description || 'Cognito token exchange failed.', 401);
    }

    const user = getCognitoUserFromTokens({
      accessToken: tokenResponse.access_token,
      idToken: tokenResponse.id_token,
    });

    return {
      token: tokenResponse.access_token,
      user,
      idToken: tokenResponse.id_token || null,
      refreshToken: tokenResponse.refresh_token || null,
      expiresIn: tokenResponse.expires_in || null,
      tokenType: tokenResponse.token_type || 'Bearer',
    };
  } finally {
    sessionStorage.removeItem(STATE_STORAGE_KEY);
    sessionStorage.removeItem(PKCE_STORAGE_KEY);
  }
};

export const logoutFromCognito = () => {
  if (!COGNITO_DOMAIN || !COGNITO_CLIENT_ID || !COGNITO_LOGOUT_URI) {
    return;
  }

  const logoutUrl = new URL('/logout', COGNITO_DOMAIN);
  logoutUrl.searchParams.set('client_id', COGNITO_CLIENT_ID);
  logoutUrl.searchParams.set('logout_uri', COGNITO_LOGOUT_URI);
  window.location.assign(logoutUrl.toString());
};
