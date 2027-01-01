import { useState } from 'react';
import { date } from './format.js';
import { useLoad } from './useLoad.js';

export default function Record({ patientId, record }) {
  return (
    <>
      <div className="panel">
        <h3>Visits</h3>
        {record.encounters.length
          ? record.encounters.map((visit) => <Visit key={visit.id} patientId={patientId} visit={visit} />)
          : <p>No visits recorded.</p>}
      </div>
      <div className="panel">
        <h3>Results</h3>
        {record.observations.length
          ? <ul>{record.observations.map((o) => (
              <li key={o.id}>
                {o.code?.text}: {o.valueQuantity?.value} {o.valueQuantity?.unit} · {date(o.effectiveDateTime)}
                {o.note?.map((n) => <div key={n.text}><small>{n.text}</small></div>)}
              </li>
            ))}</ul>
          : <p>No verified results.</p>}
      </div>
    </>
  );
}

function Visit({ patientId, visit }) {
  const [open, setOpen] = useState(false);
  return (
    <div className="visit">
      <p>{date(visit.period?.start)}: {visit.reasonCode?.[0]?.text ?? 'No reason recorded'}</p>
      <button aria-expanded={open} onClick={() => setOpen(!open)}>{open ? 'Hide notes' : 'Show notes'}</button>
      {open && <Notes path={`/api/emr/patients/${patientId}/encounters/${visit.id}/notes`} />}
    </div>
  );
}

function Notes({ path }) {
  const { data, error, loading } = useLoad(path);
  if (loading) return <p>Loading notes…</p>;
  if (error) return <p role="alert">{error.message}</p>;
  const { intake, assessments } = data;
  if (!intake && !assessments.length) return <p>No notes for this visit.</p>;
  return (
    <div className="notes">
      {intake && <p><strong>Complaint:</strong> {intake.complaint}
        {intake.allergies && <> · <strong>Allergies:</strong> {intake.allergies}</>}</p>}
      {assessments.map((a) => (
        <div key={a.id}>
          <p><strong>Assessment:</strong> {a.notes}</p>
          {a.plan && <p><strong>Plan:</strong> {a.plan}</p>}
          {a.addenda.map((x) => <p key={x.id}><strong>Addendum {date(x.createdAt)}:</strong> {x.text}</p>)}
        </div>
      ))}
    </div>
  );
}
