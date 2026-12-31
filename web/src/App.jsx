import Clinician from './Clinician.jsx';
import Patient from './Patient.jsx';
import { keycloak } from './auth.js';
import { useLoad } from './useLoad.js';

const ROLES = { admin: 'Admin', clinician: 'Clinician', nurse: 'Nurse', 'lab-technician': 'Lab technician', patient: 'Patient' };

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
  const { data: me, error } = useLoad('/api/access/me');
  const name = keycloak.tokenParsed.name || keycloak.tokenParsed.preferred_username;
  const roles = me?.roles.filter((role) => role in ROLES) ?? [];
  const staff = roles.includes('clinician') || roles.includes('nurse');

  return (
    <>
      <header>
        <strong>HealthPNexus</strong>
        <span>
          {name} {roles.map((role) => <span key={role} className="role">{ROLES[role]}</span>)}
          <button onClick={() => keycloak.logout({ redirectUri: window.location.origin + '/' })}>Sign out</button>
        </span>
      </header>
      <main>
        <p className="notice">Development version. Use made-up data only.</p>
        {error && <p role="alert">{error.message}. Is the Access service running on port 8090?</p>}
        {!me && !error && <p>Checking your account…</p>}
        {staff && <Clinician />}
        {roles.includes('patient') && <Patient />}
        {me && !staff && !roles.includes('patient')
          && <p className="panel">There are no screens for your role yet.</p>}
      </main>
    </>
  );
}
