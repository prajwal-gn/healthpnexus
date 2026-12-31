import { useState } from 'react';
import { api } from './auth.js';
import { date } from './format.js';
import { useLoad } from './useLoad.js';

const SCOPE = { EVERYTHING: 'whole record', LAB_REPORTS: 'lab reports', PRESCRIPTIONS: 'prescriptions' };

export default function Patient() {
  const [version, setVersion] = useState(0);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState(null);
  const consents = useLoad('/api/access/consents', version);
  const clinicians = useLoad('/api/access/clinicians');

  const nameOf = (id) => clinicians.data?.find((c) => c.userId === id)?.name ?? 'A clinician not in the list';
  const isActive = (c) => !c.withdrawnAt && new Date(c.expiresAt) > new Date();

  // One row per clinician and kind of access: withdrawing it ends every repeat of that consent.
  const active = new Map();
  for (const consent of consents.data?.filter(isActive) ?? []) {
    const key = `${consent.granteeId}|${consent.purpose}|${consent.scope}`;
    if (!active.has(key) || new Date(consent.expiresAt) > new Date(active.get(key).expiresAt)) {
      active.set(key, consent);
    }
  }
  const past = consents.data?.filter((c) => !isActive(c)) ?? [];

  async function change(path, body, done) {
    setBusy(true);
    setMessage(null);
    try {
      await api(path, body);
      setMessage({ text: done });
    } catch (error) {
      setMessage({ text: `That did not work. ${error.message}`, failed: true });
    }
    setBusy(false);
    setVersion((v) => v + 1);
  }

  function withdraw(consent) {
    if (window.confirm(`Stop ${nameOf(consent.granteeId)} from opening your record?`)) {
      change(`/api/access/consents/${consent.id}/withdraw`, {}, 'Consent withdrawn.');
    }
  }

  return (
    <>
      {message && <p className="panel" role={message.failed ? 'alert' : 'status'}>{message.text}</p>}
      <div className="panel">
        <h2>Who can open your record</h2>
        {consents.loading && <p>Loading…</p>}
        {consents.error && <p role="alert">{consents.error.message}</p>}
        {consents.data && !active.size && <p>Nobody has your consent.</p>}
        <ul>
          {[...active.values()].map((c) => (
            <li key={c.id}>
              <strong>{nameOf(c.granteeId)}</strong>: {SCOPE[c.scope]}, for treatment, until {date(c.expiresAt)}{' '}
              <button disabled={busy} onClick={() => withdraw(c)}>Withdraw</button>
            </li>
          ))}
        </ul>
      </div>
      {clinicians.error && <p className="panel" role="alert">{clinicians.error.message}</p>}
      {clinicians.data && (
        <Grant clinicians={clinicians.data} busy={busy}
          onGrant={(body) => change('/api/access/consents', body, 'Consent given.')} />
      )}
      {past.length > 0 && (
        <details className="panel">
          <summary>Ended consents ({past.length})</summary>
          <ul>
            {past.map((c) => (
              <li key={c.id}>
                {nameOf(c.granteeId)}: {c.withdrawnAt ? `withdrawn ${date(c.withdrawnAt)}` : `expired ${date(c.expiresAt)}`}
              </li>
            ))}
          </ul>
        </details>
      )}
    </>
  );
}

function Grant({ clinicians, busy, onGrant }) {
  const [clinician, setClinician] = useState('');
  const [days, setDays] = useState('7');

  function submit(event) {
    event.preventDefault();
    const name = clinicians.find((c) => c.userId === clinician).name;
    if (window.confirm(`Let ${name} open your whole health record for ${days} day(s)?`)) {
      onGrant({ granteeId: clinician, purpose: 'TREATMENT', scope: 'EVERYTHING', validDays: Number(days) });
      setClinician('');
    }
  }

  return (
    <form className="panel" onSubmit={submit}>
      <h2>Give consent</h2>
      <p>The clinician can then open your whole record for treatment. They must also be in your clinic.</p>
      <label htmlFor="clinician">Clinician</label>
      <select id="clinician" required value={clinician} onChange={(e) => setClinician(e.target.value)}>
        <option value="">Choose a clinician</option>
        {clinicians.map((c) => <option key={c.userId} value={c.userId}>{c.name} ({c.speciality})</option>)}
      </select>
      <label htmlFor="days">For how long</label>
      <select id="days" value={days} onChange={(e) => setDays(e.target.value)}>
        <option value="1">1 day</option>
        <option value="7">7 days</option>
        <option value="30">30 days</option>
        <option value="90">90 days</option>
      </select>
      <button type="submit" disabled={busy}>Give consent</button>
    </form>
  );
}
