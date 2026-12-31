import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// The browser talks only to this dev server, which passes API calls on to the services.
// That way the services need no cross-origin (CORS) settings.
const service = (name, port) => ({
  target: `http://127.0.0.1:${port}`,
  rewrite: (path) => path.replace(`/api/${name}`, '/api'),
});

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    strictPort: true, // Keycloak only accepts sign-ins from this port
    proxy: {
      '/api/access': service('access', 8090),
      '/api/emr': service('emr', 8091),
      '/api/twin': service('twin', 8097),
    },
  },
});
