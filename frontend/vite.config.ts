import react from '@vitejs/plugin-react';
import { loadEnv } from 'vite';
import { defineConfig } from 'vitest/config';

// In development the browser talks only to Vite (port 5173). Vite forwards /api/* to the Spring Boot
// server, so the browser sees ONE origin: no CORS configuration is needed on the backend.
// Set VITE_API_TARGET if the API is not on port 8080 (for example when that port is taken).
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, '.', '');
  return {
    plugins: [react()],
    server: {
      port: 5173,
      proxy: { '/api': { target: env.VITE_API_TARGET || 'http://localhost:8080' } },
    },
    test: {
      environment: 'jsdom',
      globals: true,
      setupFiles: './src/test/setup.ts',
      css: false,
    },
  };
});
