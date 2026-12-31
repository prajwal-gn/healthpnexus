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
  const clinics = useLoad('/api/access/clinics');

  const nameOf = (id) => clinics.data?.find((c) => c.id === id)?.name
    ?? clinicians.data?.find((c) => c.userId === id)?.name
    ?? 'Someone not in the list';
  const isActive = (c) => !c.withdrawnAt && new Date(c.expiresAt) > new Date();

  // One row per recipient and kind of access: withdrawing it ends every repeat of that consent.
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
      {clinics.error && <p className="panel" role="alert">{clinics.error.message}</p>}
      {clinicians.data && clinics.data && (
        <Grant clinics={clinics.data} clinicians={clinicians.data} busy={busy}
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

function Grant({ clinics, clinicians, busy, onGrant }) {
  const [grantee, setGrantee] = useState('');
  const [days, setDays] = useState('7');

  function submit(event) {
    event.preventDefault();
    const name = clinics.find((c) => c.id === grantee)?.name
      ?? clinicians.find((c) => c.userId === grantee).name;
    if (window.confirm(`Let ${name} open your whole health record for ${days} day(s)?`)) {
      onGrant({ granteeId: grantee, purpose: 'TREATMENT', scope: 'EVERYTHING', validDays: Number(days) });
      setGrantee('');
    }
  }

  return (
    <form className="panel" onSubmit={submit}>
      <h2>Give consent</h2>
      <p>For a clinic, the clinicians and nurses assigned to you there can open your whole record.</p>
      <label htmlFor="grantee">Clinic or clinician</label>
      <select id="grantee" required value={grantee} onChange={(e) => setGrantee(e.target.value)}>
        <option value="">Choose who</option>
        <optgroup label="Clinics">
          {clinics.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
        </optgroup>
        <optgroup label="One clinician">
          {clinicians.map((c) => <option key={c.userId} value={c.userId}>{c.name} ({c.speciality})</option>)}
        </optgroup>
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
