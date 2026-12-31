import { useState } from 'react';
import { api } from './auth.js';

const PROBLEMS = {
  400: 'Check what you entered.',
  403: 'Your role does not allow this.',
  404: 'Not found, or you no longer have access to this patient.',
  409: 'This changed in the meantime. Look at it again.',
  413: 'The file is too large. The limit is 10 MB.',
  415: 'This kind of file is not supported.',
  422: 'No text could be read from this report.',
};

/** Sends a change, says how it went, and then reloads the list. */
export function useAction() {
  const [version, setVersion] = useState(0);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState(null);

  async function run(path, body, done) {
    setBusy(true);
    setMessage(null);
    let worked = false;
    try {
      const answer = await api(path, body);
      setMessage({ text: typeof done === 'function' ? done(answer) : done });
      worked = true;
    } catch (error) {
      setMessage({ text: PROBLEMS[error.status] ?? error.message, failed: true });
    }
    setBusy(false);
    setVersion((v) => v + 1);
    return worked;
  }

  const notice = message && <p className="panel" role={message.failed ? 'alert' : 'status'}>{message.text}</p>;
  return { run, busy, version, notice };
}
