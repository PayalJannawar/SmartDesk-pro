import { useEffect, useState } from 'react';
import { useForm } from 'react-hook-form';
import { Paperclip, Sparkles } from 'lucide-react';
import api, { errMsg } from '../api.js';
import { Empty, Shell, SevBadge, SlaTimer, StatusBadge, Tabs, fmtDateTime, toast } from '../components/ui.jsx';
import { useLive } from '../ws.js';
import TicketDetail from '../components/TicketDetail.jsx';

function Prediction({ p }) {
  if (!p) return <div className="text-sm text-slate-500">Start typing and the system will predict the category, service, severity and SLA for you.</div>;
  const rows = [['Category', p.category], ['Service', p.service], ['Application', p.application], ['Location', p.location], ['Severity', <SevBadge key="s" s={p.severity} />], ['Suggested SLA', `${p.slaMinutes} minutes`]];
  return (
    <div>
      <dl className="grid grid-cols-2 gap-3">
        {rows.map(([k, v]) => <div key={k}><dt className="text-xs text-slate-500">{k}</dt><dd className="text-sm font-medium">{v}</dd></div>)}
      </dl>
      <div className="text-[11px] text-slate-500 mt-3">Confidence {Math.round(p.confidence * 100)}% · matched: {p.matched.join(', ') || '—'}</div>
      <div className="text-[11px] text-slate-500 mt-1">Ticket priority is decided by SmartDesk's incident management engine, not by you.</div>
    </div>
  );
}

export default function CustomerPortal() {
  const [tab, setTab] = useState('tickets');
  const [tickets, setTickets] = useState([]);
  const [openId, setOpenId] = useState(null);
  const [pred, setPred] = useState(null);
  const [file, setFile] = useState(null);
  const { register, handleSubmit, watch, reset, formState: { isSubmitting } } = useForm({ defaultValues: { title: '', description: '' } });

  useLive(['/topic/incidents'], () => api.get('/api/incidents').then((r) => setTickets(r.data)).catch(() => {}));

  const title = watch('title');
  const description = watch('description');
  useEffect(() => {
    if ((title + description).trim().length < 4) { setPred(null); return undefined; }
    const t = setTimeout(() => api.post('/api/predict', { title, description }).then((r) => setPred(r.data)).catch(() => {}), 350);
    return () => clearTimeout(t);
  }, [title, description]);

  const submit = async (v) => {
    const fd = new FormData();
    fd.append('title', v.title);
    fd.append('description', v.description);
    if (file) fd.append('file', file);
    try {
      const r = await api.post('/api/customer/incidents', fd);
      toast(`Ticket ${r.data.code} created`, 'ok');
      reset();
      setFile(null);
      setPred(null);
      setTab('tickets');
      setOpenId(r.data.id);
    } catch (e) { toast(errMsg(e), 'error'); }
  };

  return (
    <Shell title="Customer Portal">
      <Tabs value={tab} onChange={setTab} tabs={[{ id: 'tickets', label: `My tickets (${tickets.length})` }, { id: 'new', label: 'Report an issue' }]} />

      {tab === 'new' && (
        <div className="grid md:grid-cols-2 gap-5">
          <form onSubmit={handleSubmit(submit)} className="card space-y-3">
            <div className="h2">Report an issue</div>
            <div><label className="label">Issue title</label><input className="input" placeholder="e.g. UPI payment timeout" {...register('title', { required: true })} /></div>
            <div><label className="label">Description</label><textarea rows={6} className="input" placeholder="Tell us what happened, where, and since when…" {...register('description', { required: true })} /></div>
            <div>
              <label className="btn cursor-pointer w-fit"><Paperclip size={14} /> {file ? file.name : 'Attach screenshot (optional)'}
                <input type="file" className="hidden" onChange={(e) => setFile(e.target.files[0] || null)} /></label>
            </div>
            <button className="btn btn-primary" disabled={isSubmitting}>Submit ticket</button>
          </form>
          <div className="card">
            <div className="h2 flex items-center gap-2 mb-3"><Sparkles size={16} className="text-indigo-600" /> Automatic prediction</div>
            <Prediction p={pred} />
          </div>
        </div>
      )}

      {tab === 'tickets' && (
        <div className="card p-0 overflow-x-auto">
          <table className="w-full">
            <thead><tr>{['Ticket', 'Title', 'Service', 'Status', 'Engineer', 'SLA', 'Created'].map((h) => <th className="th" key={h}>{h}</th>)}</tr></thead>
            <tbody>
              {tickets.map((t) => (
                <tr key={t.id} className="hover:bg-slate-100/40 cursor-pointer" onClick={() => setOpenId(t.id)}>
                  <td className="td font-mono text-indigo-700">{t.code}</td>
                  <td className="td">{t.title}</td>
                  <td className="td">{t.service}</td>
                  <td className="td"><StatusBadge s={t.status} /></td>
                  <td className="td">{t.assignedEngineerName || <span className="text-slate-500">pending</span>}</td>
                  <td className="td"><SlaTimer inc={t} /></td>
                  <td className="td text-xs text-slate-600">{fmtDateTime(t.createdAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
          {tickets.length === 0 && <Empty>You have no tickets yet. Use "Report an issue".</Empty>}
        </div>
      )}
      {openId && <TicketDetail id={openId} onClose={() => setOpenId(null)} />}
    </Shell>
  );
}
