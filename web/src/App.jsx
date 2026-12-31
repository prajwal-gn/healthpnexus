import { useEffect, useState } from 'react';
import { api, keycloak } from './auth.js';

const ROLES = { admin: 'Admin', clinician: 'Clinician', 'lab-technician': 'Lab technician', patient: 'Patient' };

export default function App() {
  if (!keycloak.authenticated) {
    return (
      <main className="card">
        <h1>HealthPNexus</h1>
        <p className="notice">Development version. Use made-up data only.</p>
        <button onClick={() => keycloak.login()}>Sign in</button>
      </main>
    );
  }
  return <Home />;
}

function Home() {
  const [me, setMe] = useState(null);
  const [error, setError] = useState(null);

  useEffect(() => {
    api('/api/access/me').then(setMe).catch((e) => setError(e.message));
  }, []);

  const name = keycloak.tokenParsed.name || keycloak.tokenParsed.preferred_username;
  const roles = me ? me.roles.filter((role) => role in ROLES) : [];

  return (
    <>
      <header>
        <strong>HealthPNexus</strong>
        <button onClick={() => keycloak.logout({ redirectUri: window.location.origin + '/' })}>Sign out</button>
      </header>
      <main className="card">
        <h1>Welcome, {name}</h1>
        <p>Username: {keycloak.tokenParsed.preferred_username}</p>
        {error && <p role="alert">{error}. Is the Access service running on port 8090?</p>}
        {!me && !error && <p>Checking your account…</p>}
        {me && (
          <p>
            Role: {roles.length ? roles.map((role) => <span key={role} className="role">{ROLES[role]}</span>) : 'none'}
          </p>
        )}
        <p className="notice">Development version. Use made-up data only.</p>
      </main>
    </>
  );
}
