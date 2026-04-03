import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';
import cesium from 'vite-plugin-cesium';

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '');
  return {
    plugins: [react(), cesium()],
    server: {
      port: 5173,
      proxy: {
        // user-service user management endpoints
        '/api/v1/users': {
          target: env.VITE_PROXY_USERS || 'http://localhost:8000',
          changeOrigin: true,
        },
        // transaction service endpoints
        '/api/v1/transactions': {
          target: env.VITE_PROXY_TRANSACTIONS || 'http://localhost:7001',
          changeOrigin: true,
        },
        '/api/v1/fraud': {
          target: env.VITE_PROXY_FRAUD || 'http://localhost:7001',
          changeOrigin: true,
        },
        // audit-query-lambda: client activity feed (must be before /api catch-all)
        '^/api/v1/clients/.+/activity': {
          target: env.VITE_PROXY_AUDIT || 'http://localhost:9000',
          changeOrigin: true,
        },
        // audit-query-lambda: recent logs feed
        '/api/v1/logs': {
          target: env.VITE_PROXY_AUDIT || 'http://localhost:9000',
          changeOrigin: true,
        },
        // account-service endpoints (separate local container/port)
        '/api/v1/accounts': {
          target: env.VITE_PROXY_ACCOUNTS || 'http://localhost:8083',
          changeOrigin: true,
        },
        '/api/accounts': {
          target: env.VITE_PROXY_ACCOUNTS || 'http://localhost:8083',
          changeOrigin: true,
        },
        // audit-query local server (dashboard + client audit log)
        '/api/logs': {
          target: env.VITE_PROXY_AUDIT || 'http://localhost:9000',
          changeOrigin: true,
        },
        '/api/clients': {
          target: env.VITE_PROXY_AUDIT || 'http://localhost:9000',
          changeOrigin: true,
        },
        '/api': {
          target: env.VITE_PROXY_CLIENT || 'http://localhost:8082',
          changeOrigin: true,
        },
        // optional Cognito token endpoint proxy (used only for /dev-cognito paths)
        '/dev-cognito': {
          target: env.VITE_PROXY_COGNITO || 'https://example.auth.ap-southeast-1.amazoncognito.com',
          changeOrigin: true,
          rewrite: (path) => path.replace(/^\/dev-cognito\/token/, '/token'),
        },
      },
    },
  };
});
