import { BASE_URL, REQUEST_TIMEOUT_MS } from '../config/env';

let unauthorizedHandler = null;
let tokenProvider = () => {
    try {
        return JSON.parse(localStorage.getItem('crm_auth') || '{}')?.token || null;
    } catch {
        return null;
    }
};

export const configureApiClient = ({ onUnauthorized, getToken } = {}) => {
    if (onUnauthorized) {
        unauthorizedHandler = onUnauthorized;
    }

    if (getToken) {
        tokenProvider = getToken;
    }
};

export const createServiceError = (message, status = 500, details = null) => ({
    message,
    status,
    details,
});

const parseResponse = async (response) => {
    if (response.status === 204) {
        return null;
    }

    const contentType = response.headers.get('content-type') || '';

    if (contentType.includes('application/json')) {
        return response.json();
    }

    const text = await response.text();
    return text || null;
};

export const apiRequest = async (path, options = {}) => {
    const {
        method = 'GET',
        body,
        headers = {},
        timeoutMs = REQUEST_TIMEOUT_MS,
        skipAuth = false,
    } = options;

    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), timeoutMs);

    const token = skipAuth ? null : tokenProvider?.();
    const requestHeaders = {
        Accept: 'application/json',
        ...headers,
    };

    if (body !== undefined && body !== null) {
        requestHeaders['Content-Type'] = 'application/json';
    }

    if (token) {
        
        requestHeaders.Authorization = `Bearer ${token}`;
    }

    const url = path.startsWith('http') ? path : `${BASE_URL}${path}`;

    try {
        const response = await fetch(url, {
            method,
            headers: requestHeaders,
            body: body !== undefined && body !== null ? JSON.stringify(body) : undefined,
            signal: controller.signal,
        });

        const parsed = await parseResponse(response);

        if (!response.ok) {
            const error = createServiceError(
                parsed?.detail || parsed?.message || parsed?.error || 'Request failed.',
                response.status,
                parsed?.details || parsed
            );

            if (response.status === 401 && unauthorizedHandler) {
                unauthorizedHandler(error);
            }

            throw error;
        }

        return parsed;
    } catch (error) {
        if (error.name === 'AbortError') {
            throw createServiceError('Request timed out.', 408);
        }

        if (error.message && error.status) {
            throw error;
        }

        throw createServiceError(error.message || 'Network error.', 0);
    } finally {
        clearTimeout(timeout);
    }
};

export const apiDownload = async (path, filename, options = {}) => {
    const { timeoutMs = REQUEST_TIMEOUT_MS } = options;
    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), timeoutMs);

    const token = tokenProvider?.();
    const url = path.startsWith('http') ? path : `${BASE_URL}${path}`;

    try {
        const response = await fetch(url, {
            method: 'GET',
            headers: {
                Accept: 'application/zip',
                ...(token ? { Authorization: `Bearer ${token}` } : {}),
            },
            signal: controller.signal,
        });

        if (!response.ok) {
            const parsed = await parseResponse(response);
            const error = createServiceError(parsed?.message || 'Download failed.', response.status, parsed);
            if (response.status === 401 && unauthorizedHandler) unauthorizedHandler(error);
            throw error;
        }

        const blob = await response.blob();
        const blobUrl = URL.createObjectURL(blob);
        const anchor = document.createElement('a');
        anchor.href = blobUrl;
        anchor.download = filename;
        document.body.appendChild(anchor);
        anchor.click();
        document.body.removeChild(anchor);
        URL.revokeObjectURL(blobUrl);
    } catch (error) {
        if (error.name === 'AbortError') throw createServiceError('Request timed out.', 408);
        if (error.message && error.status) throw error;
        throw createServiceError(error.message || 'Network error.', 0);
    } finally {
        clearTimeout(timeout);
    }
};
