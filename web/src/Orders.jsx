import { useState } from 'react';
import { isClinician, keycloak } from './auth.js';
import { date } from './format.js';
import { useAction } from './useAction.jsx';
import { useLoad } from './useLoad.js';

const STATUS = { active: 'Open', completed: 'Completed', revoked: 'Cancelled' };

export default function Orders({ patientId }) {
  const action = useAction();
  const base = `/api/orders/patients/${patientId}/orders`;
  const { data, error, loading } = useLoad(base, action.version);
  const [test, setTest] = useState('');
  const [note, setNote] = useState('');

  async function order(event) {
    event.preventDefault();
    if (await action.run(base, { test, note }, 'Test ordered. It is not signed yet.')) {
      setTest('');
      setNote('');
    }
  }

  return (
    <>
      {action.notice}
      <form className="panel" onSubmit={order}>
        <h3>Order a lab test</h3>
        <label htmlFor="test">Test</label>
        <div className="row">
          <input id="test" required maxLength={200} value={test} onChange={(e) => setTest(e.target.value)} />
        </div>
        <label htmlFor="note">Note (optional)</label>
        <div className="row">
          <input id="note" maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} />
        </div>
        <button type="submit" disabled={action.busy}>Order test</button>
      </form>
      <div className="panel">
        <h3>Orders</h3>
        {loading && <p>Loading…</p>}
        {error && <p role="alert">{error.message}</p>}
        {data && !data.length && <p>No orders.</p>}
        {data?.map((o) => <Order key={o.id} order={o} base={base} action={action} />)}
      </div>
    </>
  );
}

function Order({ order, base, action }) {
  const [reason, setReason] = useState('');
  const signed = order.extension?.some((e) => e.url === 'urn:healthpnexus:signature');
  const mine = order.requester?.identifier?.value === keycloak.subject;
  // signing, completing and cancelling are for clinicians
  const open = order.status === 'active' && isClinician();

  return (
    <div className="visit">
      <p>
        <strong>{order.code?.text}</strong> · ordered {date(order.authoredOn)} ·{' '}
        {STATUS[order.status] ?? order.status} · {signed ? 'signed' : 'not signed'}
      </p>
      {order.note?.map((n) => <p key={n.text}><small>{n.text}</small></p>)}
      {open && (
        <>
          <div className="row">
            {mine && !signed && (
              <button disabled={action.busy}
                onClick={() => action.run(`${base}/${order.id}/sign`, {}, 'Order signed.')}>Sign</button>
            )}
            <button disabled={action.busy} onClick={() => action.run(`${base}/${order.id}/status`,
              { status: 'completed' }, 'Order completed.')}>Mark completed</button>
          </div>
          <details>
            <summary>Cancel this order</summary>
            <label>Reason <input value={reason} onChange={(e) => setReason(e.target.value)} /></label>
            <button disabled={action.busy || !reason.trim()} onClick={() => action.run(`${base}/${order.id}/status`,
              { status: 'cancelled', reason }, 'Order cancelled.')}>Cancel order</button>
          </details>
        </>
      )}
    </div>
  );
}
