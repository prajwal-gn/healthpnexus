import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// The browser talks only to this dev server, which passes API calls on to the services.
// That way the services need no cross-origin (CORS) settings.
const SERVICES = { access: 8090, emr: 8091, files: 8092, drafts: 8093, verify: 8094, orders: 8095, twin: 8097 };

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    strictPort: true, // Keycloak only accepts sign-ins from this port
    proxy: Object.fromEntries(Object.entries(SERVICES).map(([name, port]) => [`/api/${name}`, {
      target: `http://127.0.0.1:${port}`,
      rewrite: (path) => path.replace(`/api/${name}`, '/api/v1'),
    }])),
  },
});
