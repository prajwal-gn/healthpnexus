import { useEffect, useState } from 'react';
import { apiFile, isClinician } from './auth.js';
import { date } from './format.js';
import { useAction } from './useAction.jsx';
import { useLoad } from './useLoad.js';

const SHOWN_TYPES = ['application/pdf', 'image/png', 'image/jpeg'];
const OPEN = ['PENDING', 'CORRECTION_PENDING'];
const STATUS = { PENDING: 'Waiting for review', CORRECTION_PENDING: 'Corrected, waiting for approval',
  APPROVED: 'Approved and in the record', REJECTED: 'Rejected' };

export default function Reports({ patientId, patient }) {
  const action = useAction();
  const documents = useLoad(`/api/files/patients/${patientId}/documents`, action.version);
  const cases = useLoad(isClinician() ? `/api/verify/patients/${patientId}/verification-cases` : null,
    action.version);

  return (
    <>
      {action.notice}
      {!isClinician() && <p className="panel">Reading and verifying results is for clinicians.</p>}
      <Upload patientId={patientId} action={action} />
      {(documents.error || cases.error) && (
        <p className="panel" role="alert">{(documents.error || cases.error).message}</p>
      )}
      {(documents.loading || cases.loading) && <p className="panel">Loading…</p>}
      {documents.data && !documents.data.length && <p className="panel">No reports uploaded.</p>}
      {documents.data && cases.data && documents.data.map((document) => (
        <Report key={document.id} patientId={patientId} patient={patient} document={document} action={action}
          cases={cases.data.filter((c) => c.documentId === document.id).sort((a, b) => a.id - b.id)} />
      ))}
    </>
  );
}

function Upload({ patientId, action }) {
  const [title, setTitle] = useState('');
  const [file, setFile] = useState(null);

  async function submit(event) {
    event.preventDefault();
    const form = event.target;
    const data = new FormData();
    data.append('title', title);
    data.append('file', file);
    if (await action.run(`/api/files/patients/${patientId}/documents`, data, 'Report uploaded.')) {
      form.reset();
      setTitle('');
      setFile(null);
    }
  }

  return (
    <form className="panel" onSubmit={submit}>
      <h3>Upload a report</h3>
      <label htmlFor="title">Title</label>
      <div className="row"><input id="title" required value={title} onChange={(e) => setTitle(e.target.value)} /></div>
      <label htmlFor="file">File (PDF, PNG or JPEG, up to 10 MB)</label>
      <div><input id="file" type="file" required accept=".pdf,.png,.jpg,.jpeg"
        onChange={(e) => setFile(e.target.files[0] ?? null)} /></div>
      <button type="submit" disabled={action.busy}>Upload</button>
    </form>
  );
}

function Report({ patientId, patient, document, cases, action }) {
  const [url, setUrl] = useState(null);
  const [problem, setProblem] = useState(null);

  // Free the downloaded copy when it is closed or the screen changes.
  useEffect(() => () => url && URL.revokeObjectURL(url), [url]);

  async function view() {
    setProblem(null);
    if (url) return setUrl(null);
    try {
      const blob = await apiFile(`/api/files/patients/${patientId}/documents/${document.id}/content`);
      const type = SHOWN_TYPES.includes(document.contentType) ? document.contentType : 'application/octet-stream';
      setUrl(URL.createObjectURL(new Blob([blob], { type })));
    } catch (error) {
      setProblem(error.message);
    }
  }

  const canExtract = isClinician() && document.status === 'current' && document.contentType === 'application/pdf' && !cases.length;

  return (
    <div className="panel">
      <h3>{document.title}</h3>
      <p>Uploaded {date(document.date)}{document.status !== 'current' && ' · replaced by a newer version'}</p>
      <div className="row">
        <button onClick={view}>{url ? 'Hide report' : 'View report'}</button>
        {canExtract && (
          <button disabled={action.busy} onClick={() => action.run(
            `/api/drafts/patients/${patientId}/documents/${document.id}/drafts`, {},
            (answer) => (answer.found ? `${answer.found} result(s) found. Check each against the report.`
              : 'No results were recognised in this report.'))}>Read results</button>
        )}
      </div>
      {problem && <p role="alert">{problem}</p>}
      {url && <iframe className="report" title={document.title} src={url} />}
      {cases.map((c) => (
        <Case key={`${c.id}|${c.correctedValue}|${c.correctedUnit}`} item={c} patientId={patientId} patient={patient} action={action} />
      ))}
    </div>
  );
}

function Case({ item, patientId, patient, action }) {
  const value = item.correctedValue ?? item.originalValue;
  const unit = item.correctedUnit ?? item.originalUnit;
  const [matches, setMatches] = useState(false);
  const [collectedOn, setCollectedOn] = useState('');
  const [newValue, setNewValue] = useState('');
  const [reason, setReason] = useState('');
  const base = `/api/verify/patients/${patientId}/verification-cases/${item.id}`;
  const today = new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Kolkata' }).format(new Date());

  async function correct() {
    if (await action.run(`${base}/correct`, { correctedValue: newValue.trim(), reason }, 'Value corrected.')) {
      setNewValue('');
      setReason('');
    }
  }

  return (
    <fieldset className="case">
      <legend>{item.originalTest}</legend>
      <p>
        <strong>{value} {unit}</strong>
        {item.correctedValue && ` (report was read as ${item.originalValue} ${item.originalUnit})`}
        {' · '}{STATUS[item.status] ?? item.status}
      </p>
      {OPEN.includes(item.status) && (
        <>
          {/* Both start empty, so that approving is always a deliberate check. */}
          <label>
            <input type="checkbox" checked={matches} onChange={(e) => setMatches(e.target.checked)} />{' '}
            This report belongs to {patient.name?.[0]?.text}, born {date(patient.birthDate)}
          </label>
          <label>Sample taken on{' '}
            <input type="date" max={today} value={collectedOn} onChange={(e) => setCollectedOn(e.target.value)} />
          </label>
          <button disabled={action.busy || !matches || !collectedOn} onClick={() => action.run(`${base}/approve`,
            { patientMatches: matches, collectedOn, reviewedValue: value, reviewedUnit: unit },
            `${item.originalTest} approved.`)}>Approve</button>
          <details>
            <summary>Correct or reject</summary>
            <label>Reason <input value={reason} onChange={(e) => setReason(e.target.value)} /></label>
            <label>Correct value{' '}
              <input inputMode="decimal" value={newValue} onChange={(e) => setNewValue(e.target.value)} />
            </label>
            <div className="row">
              <button disabled={action.busy || !reason.trim() || !newValue.trim()} onClick={correct}>
                Save correction
              </button>
              <button disabled={action.busy || !reason.trim()}
                onClick={() => action.run(`${base}/reject`, { reason }, `${item.originalTest} rejected.`)}>
                Reject
              </button>
            </div>
          </details>
        </>
      )}
    </fieldset>
  );
}
