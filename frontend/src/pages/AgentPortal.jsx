import { useEffect, useRef, useState } from 'react';
import { useForm } from 'react-hook-form';
import { ArrowUpCircle, CheckCheck, Pencil, Search, Sparkles } from 'lucide-react';
import api, { errMsg } from '../api.js';
import { Modal, Shell, Tabs, toast, useMeta } from '../components/ui.jsx';
import { useLive } from '../ws.js';
import TicketDetail from '../components/TicketDetail.jsx';
import TicketTable from '../components/TicketTable.jsx';

function Fields({ register, meta }) {
  return (
    <div className="grid grid-cols-2 gap-3">
      <div><label className="label">Category</label>
        <select className="input" {...register('category')}>{meta?.categories.map((c) => <option key={c}>{c}</option>)}</select></div>
      <div><label className="label">Service</label>
        <select className="input" {...register('service')}>{meta?.services.map((s) => <option key={s.name}>{s.name}</option>)}</select></div>
      <div><label className="label">Application</label><input className="input" {...register('application')} /></div>
      <div><label className="label">Location</label><input className="input" {...register('location')} /></div>
      <div><label className="label">Severity</label>
        <select className="input" {...register('severity', { valueAsNumber: true })}>{[1, 2, 3, 4].map((s) => <option key={s} value={s}>Sev-{s} ({meta?.sla?.[s]} min SLA)</option>)}</select></div>
      <div><label className="label">Recommended team</label>
        <select className="input" {...register('team')}>{meta?.teams.map((t) => <option key={t}>{t}</option>)}</select></div>
      <div><label className="label">SLA (minutes)</label><input type="number" className="input" {...register('slaTargetMin', { valueAsNumber: true })} /></div>
    </div>
  );
}

function CreateTicket({ meta, onCreated }) {
  const { register, handleSubmit, watch, setValue, reset, formState: { dirtyFields, isSubmitting } } = useForm({ defaultValues: { title: '', description: '' } });
  const [q, setQ] = useState('');
  const [found, setFound] = useState([]);
  const [customer, setCustomer] = useState(null);
  const [pred, setPred] = useState(null);
  const dirty = useRef({});
  dirty.current = dirtyFields;
  const title = watch('title');
  const description = watch('description');

  useEffect(() => {
    const t = setTimeout(() => api.get('/api/agent/customers', { params: { q } }).then((r) => setFound(r.data)).catch(() => {}), 250);
    return () => clearTimeout(t);
  }, [q]);

  // the same prediction engine as the customer portal suggests every field; a field the agent edited is never overwritten
  useEffect(() => {
    if ((title + description).trim().length < 4) return undefined;
    const t = setTimeout(() => api.post('/api/predict', { title, description }).then((r) => {
      const p = r.data;
      setPred(p);
      const sug = { category: p.category, service: p.service, application: p.application, location: p.location, severity: p.severity, team: p.team, slaTargetMin: p.slaMinutes };
      Object.entries(sug).forEach(([k, v]) => { if (!dirty.current[k]) setValue(k, v); });
    }).catch(() => {}), 350);
    return () => clearTimeout(t);
  }, [title, description, setValue]);

  // when severity is edited by hand, follow it with the matching SLA unless the SLA itself was edited
  const sev = watch('severity');
  useEffect(() => { if (sev && meta?.sla && !dirty.current.slaTargetMin) setValue('slaTargetMin', meta.sla[sev]); }, [sev, meta, setValue]);

  const submit = async (v) => {
    try {
      const r = await api.post('/api/agent/incidents', { ...v, customerId: customer?.id || null });
      toast(`Ticket ${r.data.code} created`, 'ok');
      reset();
      setPred(null);
      setCustomer(null);
      onCreated(r.data);
    } catch (e) { toast(errMsg(e), 'error'); }
  };

  return (
    <div className="grid lg:grid-cols-3 gap-5">
      <div className="card">
        <div className="h2 mb-2">1. Customer</div>
        <div className="relative mb-2"><Search size={14} className="absolute left-3 top-3 text-slate-500" />
          <input className="input pl-8" placeholder="Search name, account no, phone, email…" value={q} onChange={(e) => setQ(e.target.value)} /></div>
        <div className="max-h-72 overflow-y-auto space-y-1">
          {found.map((c) => (
            <button key={c.id} type="button" onClick={() => setCustomer(c)}
              className={`w-full text-left rounded-lg px-3 py-2 text-sm border ${customer?.id === c.id ? 'border-indigo-500 bg-indigo-500/10' : 'border-slate-200 hover:bg-slate-100'}`}>
              <div className="font-medium">{c.name}</div>
              <div className="text-xs text-slate-500">{c.accountNo} · {c.branch} · {c.phone}</div>
            </button>
          ))}
        </div>
        {customer && <div className="text-xs text-emerald-600 mt-2">Selected: {customer.name}</div>}
      </div>

      <form onSubmit={handleSubmit(submit)} className="card lg:col-span-2 space-y-3">
        <div className="h2">2. Ticket</div>
        <div><label className="label">Title</label><input className="input" {...register('title', { required: true })} /></div>
        <div><label className="label">Description</label><textarea rows={4} className="input" {...register('description')} /></div>
        <div className="flex items-center gap-2 text-sm text-indigo-700"><Sparkles size={14} /> Suggested by the prediction engine - edit anything before submitting
          {pred && <span className="text-xs text-slate-500">(confidence {Math.round(pred.confidence * 100)}%, matched: {pred.matched.join(', ')})</span>}</div>
        <Fields register={register} meta={meta} />
        <button className="btn btn-primary" disabled={isSubmitting}>Create ticket</button>
      </form>
    </div>
  );
}

function EditModal({ id, meta, onClose }) {
  const { register, handleSubmit, reset } = useForm();
  useEffect(() => { api.get(`/api/incidents/${id}`).then((r) => reset(r.data.incident)); }, [id, reset]);
  const save = async (v) => {
    try {
      await api.put(`/api/agent/incidents/${id}`, {
        title: v.title, description: v.description, category: v.category, service: v.service, application: v.application,
        location: v.location, severity: Number(v.severity), team: v.team, slaTargetMin: Number(v.slaTargetMin),
      });
      toast('Ticket updated - heap / queue re-ordered', 'ok');
      onClose();
    } catch (e) { toast(errMsg(e), 'error'); }
  };
  return (
    <Modal title="Update ticket" onClose={onClose}>
      <form onSubmit={handleSubmit(save)} className="space-y-3">
        <div><label className="label">Title</label><input className="input" {...register('title')} /></div>
        <div><label className="label">Description</label><textarea rows={3} className="input" {...register('description')} /></div>
        <Fields register={register} meta={meta} />
        <div className="text-xs text-slate-500">Changing the severity or SLA re-computes the priority score and re-orders the heap / engineer queue instantly.</div>
        <button className="btn btn-primary">Save</button>
      </form>
    </Modal>
  );
}

export default function AgentPortal() {
  const meta = useMeta();
  const [tab, setTab] = useState('live');
  const [tickets, setTickets] = useState([]);
  const [openId, setOpenId] = useState(null);
  const [editId, setEditId] = useState(null);

  useLive(['/topic/incidents', '/topic/tick'], () => api.get('/api/incidents').then((r) => setTickets(r.data)).catch(() => {}));

  const escalate = async (t) => {
    const reason = window.prompt(`Reason for escalating ${t.code}?`, 'Customer is escalating');
    if (reason === null) return;
    try { await api.post(`/api/agent/incidents/${t.id}/escalate`, { reason }); toast(`${t.code} escalated`, 'warn'); } catch (e) { toast(errMsg(e), 'error'); }
  };
  const hold = async (t, reason) => {
    try { await api.post(`/api/agent/incidents/${t.id}/hold`, { reason }); toast(`${t.code} → ${reason === 'NONE' ? 'Open' : reason === 'CUSTOMER' ? 'Pending' : 'On-hold'}`, 'ok'); } catch (e) { toast(errMsg(e), 'error'); }
  };
  const close = async (t) => {
    try { await api.post(`/api/agent/incidents/${t.id}/close`); toast(`${t.code} closed`, 'ok'); } catch (e) { toast(errMsg(e), 'error'); }
  };

  return (
    <Shell title="Support Agent Portal">
      <Tabs value={tab} onChange={setTab} tabs={[{ id: 'live', label: `Live tickets (${tickets.length})` }, { id: 'create', label: 'Create ticket' }]} />
      {tab === 'live' && (
        <TicketTable tickets={tickets} onOpen={setOpenId} actions={(t) => (
          <>
            {t.status !== 'CLOSED' && <button className="btn text-xs" title="Update" onClick={() => setEditId(t.id)}><Pencil size={12} /></button>}
            {['UNASSIGNED', 'QUEUED', 'IN_PROGRESS'].includes(t.status) && <button className="btn text-xs" title="Escalate" onClick={() => escalate(t)}><ArrowUpCircle size={12} /> Escalate</button>}
            {['UNASSIGNED', 'QUEUED', 'IN_PROGRESS'].includes(t.status) && (t.zdStatus === 'Pending' || t.zdStatus === 'On-hold'
              ? <button className="btn text-xs" onClick={() => hold(t, 'NONE')}>Reopen</button>
              : <><button className="btn text-xs" title="Waiting for the requester" onClick={() => hold(t, 'CUSTOMER')}>Pending</button><button className="btn text-xs" title="Waiting for a third party" onClick={() => hold(t, 'THIRD_PARTY')}>On-hold</button></>)}
            {t.status === 'RESOLVED' && <button className="btn btn-ok text-xs" onClick={() => close(t)}><CheckCheck size={12} /> Close</button>}
          </>
        )} />
      )}
      {tab === 'create' && <CreateTicket meta={meta} onCreated={(i) => { setTab('live'); setOpenId(i.id); }} />}
      {openId && <TicketDetail id={openId} onClose={() => setOpenId(null)} />}
      {editId && <EditModal id={editId} meta={meta} onClose={() => setEditId(null)} />}
    </Shell>
  );
}
