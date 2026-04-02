import { USE_COGNITO_AUTH } from '../config/env';
import { apiRequest, createServiceError } from './apiClient';
import {
    completeCognitoLogin as completeCognitoLoginInternal,
    logoutFromCognito,
    startCognitoLogin,
} from './cognitoAuthService';

/**
 * Redirects the browser to the Cognito (or cognito-simulator) login page.
 * Returns null — the page navigates away so there is no return value to handle.
 * AuthContext.login() accounts for this by checking for a null response.
 */
export const login = async () => {
    if (!USE_COGNITO_AUTH) {
        throw createServiceError(
            'Cognito auth is not configured. Set VITE_COGNITO_DOMAIN, VITE_COGNITO_CLIENT_ID, and VITE_COGNITO_REDIRECT_URI in .env.',
            500
        );
    }
    await startCognitoLogin();
    return null;
};

/**
 * Called by the /auth/callback page after Cognito redirects back with a code.
 * Exchanges the code for tokens, then enriches the user object with the full
 * profile from user-service (firstName, lastName, createdAt, etc.).
 */
export const completeCognitoLogin = async ({ code, state }) => {
    if (!USE_COGNITO_AUTH) {
        throw createServiceError('Cognito auth is not enabled.', 400);
    }

    const result = await completeCognitoLoginInternal({ code, state });

    // Fetch full profile from user-service so the UI has firstName/lastName.
    // The token is not yet in localStorage at this point, so we pass it manually.
    try {
        const profile = await apiRequest(`/api/v1/users/${result.user.id}`, {
            skipAuth: true,
            headers: { Authorization: `Bearer ${result.token}` },
        });
        if (profile?.userId) {
            result.user.firstName  = profile.firstName  || '';
            result.user.lastName   = profile.lastName   || '';
            result.user.createdAt  = profile.createdAt  || result.user.createdAt;
            result.user.updatedAt  = profile.updatedAt  || null;
            result.user.isActive   = profile.status === 'ACTIVE';
        }
    } catch {
        // Non-fatal — continue with the partial user data from the JWT.
    }

    return result;
};

export const logout = async () => {
    logoutFromCognito();
    return { success: true };
};
