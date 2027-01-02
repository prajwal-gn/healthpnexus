import { useState } from 'react';
import { useAction } from './useAction.jsx';

const NUMBERS = [
  ['temperatureC', 'Temperature (°C)', '0.1'], ['pulse', 'Pulse (/min)', '1'],
  ['systolic', 'Systolic (mmHg)', '1'], ['diastolic', 'Diastolic (mmHg)', '1'],
  ['oxygenSaturation', 'Oxygen saturation (%)', '1'], ['weightKg', 'Weight (kg)', '0.1'],
];

export function NewVisit({ patientId, onSaved }) {
  const [type, setType] = useState('outpatient');
  const [reason, setReason] = useState('');
  const action = useAction();

  async function save(event) {
    event.preventDefault();
    if (await action.run(`/api/emr/patients/${patientId}/encounters`, { type, reason }, 'Visit started.')) {
      setReason('');
      onSaved();
    }
  }

  return (
    <form onSubmit={save}>
      <label htmlFor="visit-type">Visit type</label>
      <select id="visit-type" value={type} onChange={(e) => setType(e.target.value)}>
        <option value="outpatient">Outpatient</option>
        <option value="emergency">Emergency</option>
        <option value="inpatient">Inpatient</option>
      </select>
      <label htmlFor="visit-reason">Reason for visit</label>
      <input id="visit-reason" required maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} />
      <button type="submit" disabled={action.busy}>Start visit</button>
      {action.notice}
    </form>
  );
}

export function IntakeForm({ path, onSaved }) {
  const [values, setValues] = useState({});
  const action = useAction();
  const set = (name) => (e) => setValues((last) => ({ ...last, [name]: e.target.value }));

  async function save(event) {
    event.preventDefault();
    const body = {};
    Object.entries(values).forEach(([name, value]) => {
      if (value !== '') body[name] = value;
    });
    // A question marked as missing sends the reason and no value.
    ['waistCm', 'waistTapeSite', 'previousWaistCm'].forEach((name) => {
      if (body[`${name}Missing`]) delete body[name];
    });
    if (!body.waistCm) delete body.waistMeasuredOn;
    if (await action.run(path, body, 'Intake saved.')) onSaved();
  }

  const input = (name, label, props) => {
    const id = `${path}-${name}`;
    return (
      <>
        <label htmlFor={id}>{label}</label>
        <input id={id} value={values[name] ?? ''} onChange={set(name)} {...props} />
      </>
    );
  };

  const waist = (name, label, props) => (
    <>
      {input(name, label, { ...props, disabled: Boolean(values[`${name}Missing`]) })}
      <select aria-label={`Why is "${label}" missing?`} value={values[`${name}Missing`] ?? ''}
        onChange={set(`${name}Missing`)}>
        <option value="">No missing reason</option>
        <option value="UNKNOWN">Patient does not know</option>
        <option value="DECLINED">Patient declined</option>
        <option value="UNAVAILABLE">Not available</option>
      </select>
    </>
  );

  const number = { type: 'number', min: 20, max: 300, step: '0.1' };

  return (
    <form onSubmit={save}>
      <h4>Intake (can be saved only once)</h4>
      {input('complaint', 'Complaint', { required: true, maxLength: 500 })}
      {NUMBERS.map(([name, label, step]) => <div key={name}>{input(name, label, { type: 'number', step })}</div>)}
      {input('allergies', 'Allergies', { maxLength: 500 })}
      {waist('waistCm', 'Waist (cm)', number)}
      {values.waistCm && !values.waistCmMissing && input('waistMeasuredOn', 'Waist measured on',
        { type: 'date', max: new Date().toLocaleDateString('en-CA') })}
      {waist('waistTapeSite', 'Tape position', { maxLength: 100 })}
      {waist('previousWaistCm', 'Earlier waist (cm)', number)}
      <button type="submit" disabled={action.busy}>Save intake</button>
      {action.notice}
    </form>
  );
}
