import { date } from './format.js';
import { useLoad } from './useLoad.js';

const VITALS = {
  temperatureC: ['Temperature', '°C'], pulse: ['Pulse', '/min'], systolic: ['Systolic', 'mmHg'],
  diastolic: ['Diastolic', 'mmHg'], oxygenSaturation: ['Oxygen saturation', '%'], weightKg: ['Weight', 'kg'],
};
const RANGE = { low: 'Below range', high: 'Above range', within: 'Within range', no_range: 'No range given' };

/** The Digital Twin: a summary of what is recorded. */
export default function Summary({ patientId }) {
  const { data: twin, error, loading } = useLoad(`/api/twin/patients/${patientId}/twin`);
  if (loading) return <p className="panel">Loading summary…</p>;
  if (error) return <p className="panel" role="alert">{error.message}</p>;

  const vitals = Object.entries(twin.vitals?.values ?? {});
  return (
    <>
      {!twin.complete && <p className="notice">This record is long. Older entries are not included.</p>}
      <div className="panel">
        <h3>Allergies recorded</h3>
        {twin.allergyNotes.length
          ? twin.allergyNotes.map((a) => <p key={a.text}><strong>{a.text}</strong> · {date(a.recordedAt)}</p>)
          // Nothing recorded is not the same as no allergy.
          : <p>No allergy note recorded. This does not confirm that there are none.</p>}
      </div>
      <div className="panel">
        <h3>Latest vitals</h3>
        {twin.vitals && <p>Recorded {date(twin.vitals.recordedAt)}</p>}
        {vitals.length
          ? <ul>{vitals.map(([key, value]) => (
              <li key={key}>{VITALS[key]?.[0] ?? key}: {value} {VITALS[key]?.[1]}</li>
            ))}</ul>
          : <p>Not recorded.</p>}
        {twin.lastVisit && <p>Last visit {date(twin.lastVisit.date)}: {twin.lastVisit.reason}</p>}
      </div>
      <div className="panel">
        <h3>Verified results</h3>
        {twin.results.length ? (
          <table>
            <thead><tr><th>Test</th><th>Latest</th><th>Sample date</th><th>Report’s range</th><th>Earlier</th></tr></thead>
            <tbody>
              {twin.results.map((r) => (
                <tr key={`${r.test}|${r.unit}`}>
                  <td>{r.test}</td>
                  <td>{r.latest.value} {r.unit}</td>
                  <td>{date(r.latest.date)}</td>
                  <td className={r.latest.range}>
                    {RANGE[r.latest.range]}
                    {r.latest.low != null && r.latest.high != null && ` (${r.latest.low} to ${r.latest.high})`}
                  </td>
                  <td>{r.earlier.map((e) => `${e.value} on ${date(e.date)}`).join(', ') || 'None'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        ) : <p>None.</p>}
      </div>
      <div className="panel">
        <h3>Open orders</h3>
        {twin.openOrders.length
          ? <ul>{twin.openOrders.map((o) => (
              <li key={o.id}>{o.test} · ordered {date(o.orderedAt)} · {o.signed ? 'signed' : 'not signed'}</li>
            ))}</ul>
          : <p>None.</p>}
      </div>
    </>
  );
}
