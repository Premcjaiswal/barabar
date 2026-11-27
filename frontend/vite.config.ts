import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// In development the browser talks only to Vite; these paths are forwarded to the
// Spring Boot backend so the app is same-origin, exactly as it is behind Nginx in production.
const backend = 'http://localhost:8080'

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    port: 5173,
    proxy: {
      '/api': backend,
      '/actuator/health': backend,
    },
  },
})
