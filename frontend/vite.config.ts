import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

/** In development /api goes to the gateway (in Docker, nginx does the same). */
const apiTarget = process.env.API_PROXY_TARGET ?? 'http://localhost:8080';

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    strictPort: true,
    proxy: { '/api': { target: apiTarget, changeOrigin: true } },
  },
  preview: {
    port: 4173,
    strictPort: true,
    proxy: { '/api': { target: apiTarget, changeOrigin: true } },
  },
  build: {
    // never inline files as data: URLs - the Content-Security-Policy (nginx/default.conf.template) allows fonts only from 'self'
    assetsInlineLimit: 0,
    // three.js is big; it is loaded only by the lazy 3D hero chunk (not with data saver or without WebGL)
    chunkSizeWarningLimit: 1000,
  },
  test: {
    environment: 'node',
    include: ['src/**/*.test.{ts,tsx}'],
  },
});
