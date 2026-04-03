import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import cesium from 'vite-plugin-cesium';

export default defineConfig({
  plugins: [react(), cesium()],
  server: {
    port: 5173,
    proxy: {
      // user-service user management endpoints
      '/api/v1/users': {
        target: 'http://localhost:8000',
        changeOrigin: true,
      },
      // transaction service endpoints
      '/api/v1/transactions': {
        target: 'http://localhost:7001',
        changeOrigin: true,
      },
      '/api/v1/fraud': {
        target: 'http://localhost:7001',
        changeOrigin: true,
      },
      // audit-query-lambda: client activity feed (must be before /api catch-all)
      '^/api/v1/clients/.+/activity': {
        target: 'http://localhost:9000',
        changeOrigin: true,
      },
      // audit-query-lambda: recent logs feed
      '/api/v1/logs': {
        target: 'http://localhost:9000',
        changeOrigin: true,
      },
      // account-service endpoints (separate local container/port)
      '/api/v1/accounts': {
        target: 'http://localhost:8083',
        changeOrigin: true,
      },
      '/api/accounts': {
        target: 'http://localhost:8083',
        changeOrigin: true,
      },
      // audit-query local server (dashboard + client audit log)
      '/api/logs': {
        target: 'http://localhost:9000',
        changeOrigin: true,
      },
      '/api/clients': {
        target: 'http://localhost:9000',
        changeOrigin: true,
      },
      '/api': {
        target: 'http://localhost:8082',
        changeOrigin: true,
      },
      // local cognito-simulator (token generation for dev)
      '/dev-cognito': {
        target: 'http://localhost:10000',
        changeOrigin: true,
        rewrite: (path) => path.replace(/^\/dev-cognito\/token/, '/token'),
      },
    },
  },
});
