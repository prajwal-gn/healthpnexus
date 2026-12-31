import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import App from './App.jsx';
import { keycloak } from './auth.js';
import './styles.css';

const root = createRoot(document.getElementById('root'));

// Sign-in is set up once, before React starts.
keycloak
  .init({ onLoad: 'check-sso', pkceMethod: 'S256', checkLoginIframe: false })
  .then(() => root.render(<StrictMode><App /></StrictMode>))
  .catch(() => root.render(
    <main><p role="alert">Cannot reach the sign-in server. Is Keycloak running on port 8081?</p></main>,
  ));
