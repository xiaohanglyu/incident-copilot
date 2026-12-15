/// <reference types="vitest/config" />
import { fileURLToPath, URL } from 'node:url'
import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// Spring Boot owns these paths. Proxying them keeps the browser on one origin and keeps
// API responses and sign-in redirects away from the React Router fallback.
export const backendPaths = [
  '/api',
  '/oauth2',
  '/login/oauth2',
  '/logout',
  '/sign-in-error.html',
  '/signed-out.html',
]

const backendUrl = process.env.BACKEND_URL ?? 'http://localhost:8080'

export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: {
    alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) },
  },
  server: {
    port: 5173,
    strictPort: true,
    proxy: Object.fromEntries(
      // The Host header stays localhost:5173, so Spring Boot builds sign-in callback and
      // logout URLs on the frontend's origin and the browser never leaves it.
      backendPaths.map((path) => [path, { target: backendUrl, changeOrigin: false }]),
    ),
  },
  test: {
    globals: true,
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    include: ['src/**/*.test.{ts,tsx}'],
    restoreMocks: true,
  },
})
