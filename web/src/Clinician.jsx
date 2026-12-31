import { useState } from 'react';
import { api } from './auth.js';
import { date } from './format.js';
import PatientView from './PatientView.jsx';
import { useLoad } from './useLoad.js';

export default function Clinician() {
  const [chosen, setChosen] = useState(null);
  const open = (patientId) => setChosen((last) => ({ patientId, times: (last?.times ?? 0) + 1 }));

  return (
    <div className="columns">
      <aside>
        <Search onOpen={open} />
        <MyPatients onOpen={open} />
      </aside>
      <section>
        {chosen
          // The key starts a fresh view, so one patient's data is never shown under another.
          ? <PatientView key={chosen.times} patientId={chosen.patientId} />
          : <p className="panel">Search for a patient, or choose one from your clinics.</p>}
      </section>
    </div>
  );
}

function Search({ onOpen }) {
  const [mobile, setMobile] = useState('');
  const [found, setFound] = useState(null);
  const [error, setError] = useState(null);

  async function search(event) {
    event.preventDefault();
    setFound(null);
    setError(null);
    try {
      setFound(await api('/api/emr/patients/search', { mobile }));
    } catch (e) {
      setError(e.status === 400 ? 'Enter a 10-digit Indian mobile number.' : e.message);
    }
  }

  return (
    <form className="panel" onSubmit={search}>
      <h2>Find a patient</h2>
      <label htmlFor="mobile">Mobile number</label>
      <div className="row">
        <input id="mobile" inputMode="tel" value={mobile} onChange={(e) => setMobile(e.target.value)} />
        <button type="submit">Search</button>
      </div>
      {error && <p role="alert">{error}</p>}
      {found && !found.length && <p>No patient has this number.</p>}
      {found?.map((p) => (
        <button type="button" key={p.id} className="item" onClick={() => onOpen(p.id)}>
          {p.name}, born {date(p.birthDate)}
        </button>
      ))}
    </form>
  );
}

function MyPatients({ onOpen }) {
  const { data, error, loading } = useLoad('/api/access/clinics/mine');

  return (
    <div className="panel">
      <h2>My clinics</h2>
      {loading && <p>Loading…</p>}
      {error && <p role="alert">{error.message}</p>}
      {data && !data.length && <p>You are not in a clinic yet.</p>}
      {data?.map((clinic) => (
        <details key={clinic.id}>
          <summary>{clinic.name} ({clinic.patients.length})</summary>
          {clinic.patients.map((p) => (
            <button key={p.patientId} className="item" onClick={() => onOpen(p.patientId)}>
              Patient {p.patientId}
            </button>
          ))}
        </details>
      ))}
    </div>
  );
}
