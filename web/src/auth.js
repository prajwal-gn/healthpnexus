import Keycloak from 'keycloak-js';

// Tokens are kept in memory only, never in browser storage.
export const keycloak = new Keycloak({
  url: 'http://localhost:8081',
  realm: 'healthpnexus',
  clientId: 'healthpnexus-web',
});

/** Calls a service with the signed-in user's token. */
export async function api(path, options = {}) {
  try {
    await keycloak.updateToken(30);
  } catch {
    await keycloak.login();
  }
  const response = await fetch(path, {
    ...options,
    headers: { ...options.headers, Authorization: `Bearer ${keycloak.token}` },
  });
  if (!response.ok) {
    throw new Error(`Request failed (HTTP ${response.status})`);
  }
  return response.status === 204 ? null : response.json();
}
