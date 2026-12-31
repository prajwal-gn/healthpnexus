import Keycloak from 'keycloak-js';

// Tokens are kept in memory only, never in browser storage.
export const keycloak = new Keycloak({
  url: 'http://localhost:8081',
  realm: 'healthpnexus',
  clientId: 'healthpnexus-web',
});

/** Calls a service with the signed-in user's token. A body is sent as JSON in a POST. */
export async function api(path, body) {
  try {
    await keycloak.updateToken(30);
  } catch {
    await keycloak.login();
  }
  const headers = { Authorization: `Bearer ${keycloak.token}` };
  const response = await fetch(path, body === undefined
    ? { headers }
    : { method: 'POST', headers: { ...headers, 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
  if (!response.ok) {
    const error = new Error(`Request failed (HTTP ${response.status})`);
    error.status = response.status;
    throw error;
  }
  return response.status === 204 ? null : response.json();
}
