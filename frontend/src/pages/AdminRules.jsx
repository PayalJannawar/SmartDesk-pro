import { useEffect, useState } from 'react';
import { Clock, Play, Plus, Trash2, Zap } from 'lucide-react';
import api, { errMsg } from '../api.js';
import { Empty, Modal, toast } from '../components/ui.jsx';

const blank = () => ({ name: '', kind: 'TRIGGER', events: ['TICKET_CREATED'], all: [], any: [], actions: [{ type: 'ADD_TAG', value: '' }], active: true });
const cond = (c) => `${c.field} ${String(c.op).replace(/_/g, ' ')} ${c.value}`;
const act = (a) => (a.value ? `${a.type.replace(/_/g, ' ').toLowerCase()}: ${a.value}` : a.type.replace(/_/g, ' ').toLowerCase());

/** Condition rows: field / operator / value. */
function CondRows({ title, rows, onChange, meta, kind }) {
  const fields = meta.fields.filter((f) => kind === 'AUTOMATION' || !f.timeBased);
  const set = (i, patch) => onChange(rows.map((r, j) => (j === i ? { ...r, ...patch } : r)));
  return (
    <div>
      <div className="flex items-center justify-between mb-1">
        <span className="text-xs font-semibold uppercase text-slate-500">{title}</span>
        <button type="button" className="btn" onClick={() => onChange([...rows, { field: fields[0].key, op: fields[0].ops[0], value: '' }])}><Plus size={14} /> Add</button>
      </div>
      {rows.length === 0 && <div className="text-xs text-slate-400">none</div>}
      {rows.map((r, i) => {
        const f = meta.fields.find((x) => x.key === r.field) || fields[0];
        return (
          <div key={i} className="flex gap-2 mb-1">
            <select className="input" value={r.field} onChange={(e) => { const nf = meta.fields.find((x) => x.key === e.target.value); set(i, { field: nf.key, op: nf.ops[0] }); }}>
              {fields.map((x) => <option key={x.key} value={x.key}>{x.key}</option>)}
            </select>
            <select className="input" value={r.op} onChange={(e) => set(i, { op: e.target.value })}>
              {f.ops.map((o) => <option key={o} value={o}>{o.replace(/_/g, ' ')}</option>)}
            </select>
            <input className="input" value={r.value} placeholder="value" onChange={(e) => set(i, { value: e.target.value })} />
            <button type="button" className="btn" onClick={() => onChange(rows.filter((_, j) => j !== i))}><Trash2 size={14} /></button>
          </div>
        );
      })}
    </div>
  );
}

function Editor({ initial, meta, onClose, onSaved }) {
  const [r, setR] = useState(initial);
  const [busy, setBusy] = useState(false);
  const set = (patch) => setR({ ...r, ...patch });
  const toggleEvent = (e) => set({ events: r.events.includes(e) ? r.events.filter((x) => x !== e) : [...r.events, e] });
  const setAction = (i, patch) => set({ actions: r.actions.map((x, j) => (j === i ? { ...x, ...patch } : x)) });
  const save = async () => {
    setBusy(true);
    try {
      const body = { name: r.name, kind: r.kind, events: r.events, all: r.all, any: r.any, actions: r.actions, active: r.active };
      if (r.id) await api.put(`/api/admin/rules/${r.id}`, body); else await api.post('/api/admin/rules', body);
      toast('Rule saved', 'ok');
      onSaved();
    } catch (e) { toast(errMsg(e), 'error'); } finally { setBusy(false); }
  };
  return (
    <Modal title={r.id ? 'Edit rule' : 'New rule'} onClose={onClose} wide>
      <div className="space-y-3">
        <div className="grid grid-cols-3 gap-2">
          <input className="input col-span-2" placeholder="Rule name" value={r.name} onChange={(e) => set({ name: e.target.value })} />
          <select className="input" value={r.kind} disabled={!!r.id} onChange={(e) => set({ kind: e.target.value, all: [], any: [] })}>
            <option value="TRIGGER">Trigger (on an event)</option>
            <option value="AUTOMATION">Automation (on a schedule)</option>
          </select>
        </div>
        {r.kind === 'TRIGGER' && (
          <div>
            <span className="text-xs font-semibold uppercase text-slate-500">Runs when</span>
            <div className="flex flex-wrap gap-2 mt-1">
              {meta.events.map((e) => (
                <label key={e} className="text-xs flex items-center gap-1"><input type="checkbox" checked={r.events.includes(e)} onChange={() => toggleEvent(e)} />{e.replace('TICKET_', '').toLowerCase()}</label>
              ))}
            </div>
          </div>
        )}
        <CondRows title="All of these must be true" rows={r.all} onChange={(all) => set({ all })} meta={meta} kind={r.kind} />
        <CondRows title="And at least one of these (optional)" rows={r.any} onChange={(any) => set({ any })} meta={meta} kind={r.kind} />
        <div>
          <div className="flex items-center justify-between mb-1">
            <span className="text-xs font-semibold uppercase text-slate-500">Then</span>
            <button type="button" className="btn" onClick={() => set({ actions: [...r.actions, { type: 'ADD_TAG', value: '' }] })}><Plus size={14} /> Add</button>
          </div>
          {r.actions.map((a, i) => (
            <div key={i} className="flex gap-2 mb-1">
              <select className="input" value={a.type} onChange={(e) => setAction(i, { type: e.target.value, value: '' })}>
                {meta.actions.map((x) => <option key={x} value={x}>{x.replace(/_/g, ' ').toLowerCase()}</option>)}
              </select>
              {a.type === 'SET_PRIORITY' ? (
                <select className="input" value={a.value} onChange={(e) => setAction(i, { value: e.target.value })}>
                  <option value="">choose…</option>{meta.priorities.map((p) => <option key={p}>{p}</option>)}
                </select>
              ) : a.type === 'SET_HOLD' ? (
                <select className="input" value={a.value} onChange={(e) => setAction(i, { value: e.target.value })}>
                  <option value="">choose…</option><option value="CUSTOMER">CUSTOMER (Pending)</option><option value="THIRD_PARTY">THIRD_PARTY (On-hold)</option><option value="NONE">NONE (Open)</option>
                </select>
              ) : a.type === 'CLOSE' ? <div className="input text-slate-400">no value</div> : (
                <input className="input" placeholder={a.type.includes('TAG') ? 'tag-name' : 'value'} value={a.value} onChange={(e) => setAction(i, { value: e.target.value })} />
              )}
              <button type="button" className="btn" onClick={() => set({ actions: r.actions.filter((_, j) => j !== i) })}><Trash2 size={14} /></button>
            </div>
          ))}
        </div>
        <div className="flex justify-end gap-2 pt-2">
          <button className="btn" onClick={onClose}>Cancel</button>
          <button className="btn btn-primary" disabled={busy} onClick={save}>Save rule</button>
        </div>
      </div>
    </Modal>
  );
}

export default function AdminRules() {
  const [meta, setMeta] = useState(null);
  const [rows, setRows] = useState(null);
  const [editing, setEditing] = useState(null);
  const [ticket, setTicket] = useState('');
  const [event, setEvent] = useState('TICKET_UPDATED');
  const [dry, setDry] = useState(null);
  const [report, setReport] = useState(null);

  const load = () => api.get('/api/admin/rules').then((r) => setRows(r.data)).catch((e) => toast(errMsg(e), 'error'));
  useEffect(() => { api.get('/api/admin/rules/meta').then((r) => setMeta(r.data)).catch((e) => toast(errMsg(e), 'error')); load(); }, []);

  const toggle = (id) => api.post(`/api/admin/rules/${id}/toggle`).then(load).catch((e) => toast(errMsg(e), 'error'));
  const remove = (id) => { if (window.confirm('Delete this rule?')) api.delete(`/api/admin/rules/${id}`).then(load).catch((e) => toast(errMsg(e), 'error')); };
  const run = (dryRun) => api.post('/api/admin/rules/run-automations', { dryRun }).then((r) => { setReport(r.data); load(); }).catch((e) => toast(errMsg(e), 'error'));
  const preview = () => {
    const t = ticket.trim();
    const id = /^inc-/i.test(t) ? Number(t.slice(4)) - 1000 : Number(t);
    if (!id) { toast('Enter a ticket like INC-1056', 'error'); return; }
    api.post('/api/admin/rules/dry-run', { ticketId: id, event }).then((r) => setDry(r.data)).catch((e) => toast(errMsg(e), 'error'));
  };

  if (!meta || !rows) return <div className="text-slate-500 text-sm p-6">Loading…</div>;
  return (
    <div className="space-y-4">
      <div className="card">
        <div className="flex items-center justify-between mb-2">
          <div>
            <div className="font-semibold">Business rules</div>
            <div className="text-xs text-slate-500">Triggers react to ticket events. Automations run on a schedule over tickets and must cancel their own condition.</div>
          </div>
          <button className="btn btn-primary" onClick={() => setEditing(blank())}><Plus size={14} /> New rule</button>
        </div>
        {rows.length === 0 ? <Empty>No rules yet.</Empty> : (
          <table className="w-full">
            <thead><tr>{['On', 'Rule', 'When', 'If', 'Then', 'Fired', ''].map((h) => <th key={h} className="th">{h}</th>)}</tr></thead>
            <tbody>
              {rows.map(({ rule, fireCount }) => (
                <tr key={rule.id} className={rule.active ? '' : 'opacity-50'}>
                  <td className="td"><input type="checkbox" checked={rule.active} onChange={() => toggle(rule.id)} /></td>
                  <td className="td font-medium"><button className="text-left text-indigo-700 hover:underline" onClick={() => setEditing({ ...rule })}>{rule.name}</button></td>
                  <td className="td text-xs">{rule.kind === 'TRIGGER' ? <span className="inline-flex items-center gap-1"><Zap size={12} />{rule.events.map((e) => e.replace('TICKET_', '').toLowerCase()).join(', ')}</span> : <span className="inline-flex items-center gap-1"><Clock size={12} />schedule</span>}</td>
                  <td className="td text-xs">{[...rule.all.map(cond), ...(rule.any.length ? ['any of: ' + rule.any.map(cond).join(' | ')] : [])].join(' AND ') || 'always'}</td>
                  <td className="td text-xs">{rule.actions.map(act).join('; ')}</td>
                  <td className="td font-mono">{fireCount}</td>
                  <td className="td"><button className="btn" onClick={() => remove(rule.id)}><Trash2 size={14} /></button></td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>

      <div className="grid md:grid-cols-2 gap-4">
        <div className="card space-y-2">
          <div className="font-semibold">Preview on a ticket</div>
          <div className="text-xs text-slate-500">Shows which rules would fire and why or why not. Changes nothing.</div>
          <div className="flex gap-2">
            <input className="input" placeholder="INC-1056" value={ticket} onChange={(e) => setTicket(e.target.value)} />
            <select className="input" value={event} onChange={(e) => setEvent(e.target.value)}>{meta.events.map((e) => <option key={e}>{e}</option>)}</select>
            <button className="btn btn-primary" onClick={preview}><Play size={14} /> Preview</button>
          </div>
          {dry && dry.map((d, i) => (
            <div key={i} className="border border-slate-200 rounded-lg p-2 text-xs">
              <div className="flex items-center justify-between"><b>{d.ruleName}</b><span className={`badge ${d.matched ? 'bg-emerald-100 text-emerald-700' : 'bg-slate-100 text-slate-500'}`}>{d.matched ? 'would fire' : d.eventMatches ? 'conditions not met' : 'other event'}</span></div>
              {d.conditions.map((c, j) => <div key={j} className={c.passed ? 'text-emerald-700' : 'text-slate-500'}>{c.passed ? '✓' : '✗'} {cond(c.condition)} <span className="text-slate-400">(is {c.actual})</span></div>)}
            </div>
          ))}
        </div>

        <div className="card space-y-2">
          <div className="font-semibold">Automations</div>
          <div className="text-xs text-slate-500">Run automatically every hour. Run them now to see the effect straight away.</div>
          <div className="flex gap-2">
            <button className="btn" onClick={() => run(true)}>Preview run</button>
            <button className="btn btn-primary" onClick={() => run(false)}><Play size={14} /> Run now</button>
          </div>
          {report && (
            <div className="text-xs space-y-1">
              <div>{report.dryRun ? 'Preview: ' : ''}{report.rulesEvaluated} automation(s), {report.ticketsChecked} checks, <b>{report.matched} match(es)</b>, {report.applied} applied{report.truncated ? ' - limit reached, the rest follows next run' : ''}.</div>
              {report.matches.map((m, i) => <div key={i} className="border border-slate-200 rounded p-1"><b>{m.code}</b> - {m.rule}: {m.results.join('; ')}</div>)}
            </div>
          )}
        </div>
      </div>

      {editing && <Editor initial={editing} meta={meta} onClose={() => setEditing(null)} onSaved={() => { setEditing(null); load(); }} />}
    </div>
  );
}
