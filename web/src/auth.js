import Keycloak from 'keycloak-js';

// Tokens are kept in memory only, never in browser storage.
export const keycloak = new Keycloak({
  url: 'http://localhost:8081',
  realm: 'healthpnexus',
  clientId: 'healthpnexus-web',
});

async function call(path, options = {}) {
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
    // every service answers an error with {"error": {"code", "message", "requestId"}}
    const problem = (await response.json().catch(() => null))?.error;
    const error = new Error(problem?.message ?? `Request failed (HTTP ${response.status})`);
    error.status = response.status;
    throw error;
  }
  return response;
}

/** Calls a service with the signed-in user's token. A body is sent in a POST, as JSON or as a form. */
export async function api(path, body) {
  let options;
  if (body instanceof FormData) {
    options = { method: 'POST', body };
  } else if (body !== undefined) {
    options = { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) };
  }
  const response = await call(path, options);
  if (response.status === 204) return null;
  const text = await response.text();
  const answer = text ? JSON.parse(text) : null;
  // some services wrap the result as {success, message, data, timestamp}
  return answer?.success === true && 'data' in answer && 'timestamp' in answer ? answer.data : answer;
}

/** Some actions are for clinicians only. The services enforce this; the screens just hide the buttons. */
export const isClinician = () => keycloak.tokenParsed?.realm_access?.roles.includes('clinician') ?? false;

/** Downloads a file. A plain link cannot send the token. */
export async function apiFile(path) {
  return (await call(path)).blob();
}
