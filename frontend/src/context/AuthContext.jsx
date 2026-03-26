import { createContext, useCallback, useEffect, useMemo, useState } from 'react';
import {
  completeCognitoLogin as completeCognitoLoginService,
  login as authLogin,
  logout as authLogout,
} from '../services/authService';
import { ROLES } from '../config/roles';
import { configureApiClient } from '../services/apiClient';

const AUTH_STORAGE_KEY = 'crm_auth';
const ROOT_USER_ID = 'u-1';

const normalizeRootUserRole = (user) => {
  if (!user) {
    return user;
  }

  if (user.id === ROOT_USER_ID && user.role === ROLES.ADMIN) {
    return {
      ...user,
      role: ROLES.ROOT,
    };
  }

  return user;
};

export const AuthContext = createContext(null);

const buildInitialState = () => ({
  user: null,
  token: null,
  loading: true,
});

function AuthProvider({ children }) {
  const [state, setState] = useState(buildInitialState);

  const clearAuth = useCallback(({ redirectToLogin = false } = {}) => {
    localStorage.removeItem(AUTH_STORAGE_KEY);
    localStorage.removeItem('crm_token');
    setState({ user: null, token: null, loading: false });

    if (redirectToLogin && typeof window !== 'undefined' && !window.location.pathname.startsWith('/login')) {
      window.location.replace('/login');
    }
  }, []);

  const hydrateFromStorage = useCallback(() => {    // Hydrate = restore React state from stored data (localStorage)
    try {
      const raw = localStorage.getItem(AUTH_STORAGE_KEY);
      if (!raw) {
        setState({ user: null, token: null, loading: false });
        return;
      }

      const parsed = JSON.parse(raw);
      if (!parsed?.token || !parsed?.user) {
        setState({ user: null, token: null, loading: false });
        return;
      }

      const normalizedUser = normalizeRootUserRole(parsed.user);
      const nextState = { user: normalizedUser, token: parsed.token, loading: false };

      localStorage.setItem(AUTH_STORAGE_KEY, JSON.stringify(nextState));
      setState(nextState);
    } catch {
      setState({ user: null, token: null, loading: false });
    }
  }, []);

  const login = useCallback(async (email, password) => {
    const response = await authLogin({ email, password });
    if (!response) {
      return null;
    }

    const normalizedUser = normalizeRootUserRole(response.user);

    const nextState = {
      user: normalizedUser,
      token: response.token,
      loading: false,
    };

    localStorage.setItem(AUTH_STORAGE_KEY, JSON.stringify(nextState));
    setState(nextState);

    return normalizedUser;
  }, []);

  const completeCognitoLogin = useCallback(async (code, stateParam) => {
    const response = await completeCognitoLoginService({ code, state: stateParam });
    console.log('[AuthContext] completeCognitoLogin response:', { user: response.user, hasToken: !!response.token });
    const normalizedUser = normalizeRootUserRole(response.user);
    console.log('[AuthContext] normalizedUser:', normalizedUser);

    const nextState = {
      user: normalizedUser,
      token: response.token,
      loading: false,
    };

    localStorage.setItem(AUTH_STORAGE_KEY, JSON.stringify(nextState));
    setState(nextState);

    return normalizedUser;
  }, []);

  const logout = useCallback(async () => {
    clearAuth();
    await authLogout();
  }, [clearAuth]);

  useEffect(() => {
    hydrateFromStorage();
  }, [hydrateFromStorage]);

  useEffect(() => {
    configureApiClient({
      getToken: () => state.token || JSON.parse(localStorage.getItem(AUTH_STORAGE_KEY) || '{}')?.token,
      // Ensure expired/invalid tokens always force a clean sign-out and login redirect.
      onUnauthorized: () => clearAuth({ redirectToLogin: true }),
    });
  }, [state.token, clearAuth]);

  const value = useMemo(
    () => ({
      user: state.user,
      token: state.token,
      role: state.user?.role || null,
      loading: state.loading,
      isAuthenticated: Boolean(state.user && state.token),
      login,
      completeCognitoLogin,
      logout,
      hydrateFromStorage,
    }),
    [state, login, completeCognitoLogin, logout, hydrateFromStorage]
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export default AuthProvider;
