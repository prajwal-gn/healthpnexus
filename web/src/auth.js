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

// One key for each thing the user asks to create. It is kept until the server has clearly answered,
// so pressing the button again after a lost connection cannot create a second record.
const keys = new Map();

// Only these creates check the key, so only these are safe to send again automatically.
const KEYED = /\/patients\/[^/]+\/(orders|encounters|documents)$|\/(assessments|addenda|versions|consents|tasks)$|\/emr\/patients$/;

/** True when we cannot tell whether the server did it. */
const unsure = (error) => !error.status || error.status >= 500 || error.status === 409;

async function post(path, payload, what, headers = {}) {
  const action = `${path}\n${what}`;
  const key = keys.get(action) ?? crypto.randomUUID();
  keys.set(action, key);
  const options = { method: 'POST', headers: { ...headers, 'Idempotency-Key': key }, body: payload };
  // a lost connection or a busy server is tried twice more, after a short and then a longer wait
  const waits = KEYED.test(path) ? [500, 1500] : [];
  for (let attempt = 0; ; attempt += 1) {
    try {
      const response = await call(path, options);
      keys.delete(action);
      return response;
    } catch (error) {
      const passing = !error.status || [502, 503, 504].includes(error.status);
      if (!passing || attempt >= waits.length) {
        if (!unsure(error)) keys.delete(action);
        throw error;
      }
      await new Promise((resolve) => { setTimeout(resolve, waits[attempt]); });
    }
  }
}

/** What is in a form, to tell one upload from another. */
const describe = (form) => JSON.stringify([...form].map(([name, value]) =>
  [name, value instanceof Blob ? [value.name, value.size, value.lastModified] : value]));

/** Calls a service with the signed-in user's token. A body is sent in a POST, as JSON or as a form. */
export async function api(path, body) {
  let response;
  if (body instanceof FormData) {
    response = await post(path, body, describe(body));
  } else if (body !== undefined) {
    const json = JSON.stringify(body);
    response = await post(path, json, json, { 'Content-Type': 'application/json' });
  } else {
    response = await call(path);
  }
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
