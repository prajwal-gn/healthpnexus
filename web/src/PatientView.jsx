import { useState } from 'react';
import Record from './Record.jsx';
import Summary from './Summary.jsx';
import { date } from './format.js';
import { useLoad } from './useLoad.js';

export default function PatientView({ patientId }) {
  const [tab, setTab] = useState('Summary');
  const id = encodeURIComponent(patientId);
  const record = useLoad(`/api/emr/patients/${id}/record`);

  if (record.loading) {
    return <p className="panel">Loading patient {patientId}…</p>;
  }
  if (record.error) {
    return (
      <div className="panel">
        <h2>Patient {patientId}</h2>
        <p role="alert">{record.error.status === 404 ? 'You cannot open this record.' : record.error.message}</p>
        {record.error.status === 404 && (
          <p>Access needs the patient’s consent and a shared clinic, or your assignment. Patients under 18, or without a login,
            cannot be opened yet.</p>
        )}
      </div>
    );
  }

  const { patient } = record.data;
  return (
    <>
      <div className="panel patient">
        <h2>{patient.name?.[0]?.text ?? 'Name not recorded'}</h2>
        <p>Born {date(patient.birthDate)} · {patient.gender} · Patient {patient.id}</p>
        <div className="row">
          {['Summary', 'Record'].map((name) => (
            <button key={name} aria-pressed={tab === name} onClick={() => setTab(name)}>{name}</button>
          ))}
        </div>
      </div>
      {tab === 'Summary' ? <Summary patientId={id} /> : <Record patientId={id} record={record.data} />}
    </>
  );
}
