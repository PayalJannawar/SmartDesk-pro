import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// The dev server proxies the REST API and the STOMP WebSocket to Spring Boot on :8080.
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': 'http://localhost:8080',
      '/ws': { target: 'http://localhost:8080', ws: true },
    },
  },
});
