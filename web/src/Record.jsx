import { useState } from 'react';
import { IntakeForm, NewVisit } from './Intake.jsx';
import { isClinician } from './auth.js';
import { date } from './format.js';
import { useAction } from './useAction.jsx';
import { useLoad } from './useLoad.js';

export default function Record({ patientId, record, onSaved }) {
  return (
    <>
      <div className="panel">
        <h3>Visits</h3>
        <details>
          <summary>New visit</summary>
          <NewVisit patientId={patientId} onSaved={onSaved} />
        </details>
        {record.encounters.length
          ? record.encounters.map((visit) => <Visit key={visit.id} patientId={patientId} visit={visit} onSaved={onSaved} />)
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

function Visit({ patientId, visit, onSaved }) {
  const [open, setOpen] = useState(false);
  const action = useAction();
  const finished = visit.status === 'finished';

  async function finish() {
    if (!window.confirm('Finish this visit? No intake can be added afterwards.')) return;
    const path = `/api/emr/patients/${patientId}/encounters/${visit.id}/finish`;
    if (await action.run(path, {}, 'Visit finished.')) onSaved();
  }

  return (
    <div className="visit">
      <p>{date(visit.period?.start)}: {visit.reasonCode?.[0]?.text ?? 'No reason recorded'}{finished && ' (finished)'}</p>
      <button aria-expanded={open} onClick={() => setOpen(!open)}>{open ? 'Hide notes' : 'Show notes'}</button>
      {!finished && isClinician() && <button disabled={action.busy} onClick={finish}>Finish visit</button>}
      {action.notice}
      {open && <Notes path={`/api/emr/patients/${patientId}/encounters/${visit.id}/notes`}
        finished={finished} />}
    </div>
  );
}

function Notes({ path, finished }) {
  const [version, setVersion] = useState(0);
  const action = useAction();
  const { data, error, loading } = useLoad(path, version + action.version);
  if (loading && !data) return <p>Loading notes…</p>;
  if (error) return <p role="alert">{error.message}</p>;
  const { intake, assessments } = data;
  return (
    <div className="notes">
      {!intake && finished && <p>No intake was recorded for this visit.</p>}
      {!intake && !finished && <IntakeForm path={path.replace(/notes$/, 'intake')} onSaved={() => setVersion((v) => v + 1)} />}
      {intake && <p><strong>Complaint:</strong> {intake.complaint}
        {intake.allergies && <> · <strong>Allergies:</strong> {intake.allergies}</>}</p>}
      {intake && <Vitals intake={intake} />}
      {intake && <p>
        <strong>Waist:</strong> {answer(intake, 'waistCm', ' cm')}
        {intake.waistMeasuredOn && ` (${date(intake.waistMeasuredOn)})`}
        {' · '}<strong>Tape position:</strong> {answer(intake, 'waistTapeSite')}
        {' · '}<strong>Earlier waist:</strong> {answer(intake, 'previousWaistCm', ' cm')}
      </p>}
      {intake && (
        <>
          {intake.addenda?.map((x) => (
            <p key={x.id}><strong>Intake addendum {date(x.createdAt)}:</strong> {x.text}</p>
          ))}
          {action.notice}
          <AddendumForm busy={action.busy}
            onSave={(text) => action.run(path.replace(/notes$/, 'intake/addenda'), { text }, 'Addendum saved.')} />
        </>
      )}
      {intake && finished && <Completeness path={path.replace(/notes$/, 'completeness')} />}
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

function AddendumForm({ busy, onSave }) {
  const [text, setText] = useState('');

  async function save(event) {
    event.preventDefault();
    if (await onSave(text)) setText('');
  }

  return (
    <form onSubmit={save}>
      <label>Correct or add to the intake
        <input required maxLength={5000} value={text} onChange={(e) => setText(e.target.value)} />
      </label>
      <button type="submit" disabled={busy}>Save addendum</button>
    </form>
  );
}

function Vitals({ intake }) {
  const { temperatureC, pulse, systolic, diastolic, oxygenSaturation, weightKg } = intake;
  const recorded = [
    ['Temperature', temperatureC, ' °C'],
    ['Pulse', pulse, ' /min'],
    ['Blood pressure', systolic == null ? null : `${systolic}/${diastolic}`, ' mmHg'],
    ['Oxygen saturation', oxygenSaturation, '%'],
    ['Weight', weightKg, ' kg'],
  ].filter(([, value]) => value != null);
  return (
    <p>
      {recorded.length
        ? recorded.map(([label, value, unit], i) => (
            <span key={label}>{i > 0 && ' · '}<strong>{label}:</strong> {value}{unit}</span>
          ))
        : 'No vital signs recorded.'}
    </p>
  );
}

const QUESTIONS = {
  waistCm: 'Waist', waistMeasuredOn: 'Date measured', waistTapeSite: 'Tape position', previousWaistCm: 'Earlier waist',
};
const STATUSES = {
  ANSWERED: 'answered', UNKNOWN: 'unknown', DECLINED: 'declined', UNAVAILABLE: 'unavailable',
  NOT_RECORDED: 'not recorded', NOT_NEEDED: 'not needed',
};

function Completeness({ path }) {
  const [open, setOpen] = useState(false);
  return (
    <div>
      <button aria-expanded={open} onClick={() => setOpen(!open)}>
        {open ? 'Hide completeness check' : 'Check intake completeness'}
      </button>
      {open && <CompletenessResult path={path} />}
    </div>
  );
}

function CompletenessResult({ path }) {
  const { data, error } = useLoad(path);
  if (error) return <p role="alert">{error.message}</p>;
  if (!data) return <p>Checking…</p>;
  return (
    <>
      <p><small>Original intake only. Addenda are not included.</small></p>
      <ul>
        {data.answers.map((a) => <li key={a.field}>{QUESTIONS[a.field]}: {STATUSES[a.status]}</li>)}
      </ul>
    </>
  );
}

function answer(intake, name, unit = '') {
  if (intake[name] != null) return `${intake[name]}${unit}`;
  return intake[`${name}Missing`]?.toLowerCase() ?? 'not recorded';
}
