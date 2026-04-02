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
        target: 'http://localhost:7000',
        changeOrigin: true,
      },
      '/api/v1/fraud': {
        target: 'http://localhost:7000',
        changeOrigin: true,
      },
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true,
      },
      // local cognito-simulator (token generation for dev)
      '/dev-cognito': {
        target: 'http://localhost:9999',
        changeOrigin: true,
        rewrite: (path) => path.replace(/^\/dev-cognito\/token/, '/token'),
      },
    },
  },
});
