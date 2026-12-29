import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'
import { fakeGateway } from './dev/fakeGateway.ts'

const GATEWAY = 'http://localhost:8088'
const GATEWAY_PATHS = ['/api', '/csrf', '/logout', '/oauth2', '/login/oauth2', '/login/callback']

export default defineConfig(({ mode }) => ({
  plugins: [react(), tailwindcss(), ...(mode === 'fake' ? [fakeGateway()] : [])],
  server: {
    port: 5173,
    strictPort: true,
    proxy: mode === 'fake' ? {} : Object.fromEntries(GATEWAY_PATHS.map((path) => [path, GATEWAY])),
  },
  test: {
    include: ['src/**/*.test.ts', 'dev/**/*.test.ts'],
  },
}))
