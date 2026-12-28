import { useEffect, useState } from 'react';
import { Bar, BarChart, CartesianGrid, Legend, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import { ArrowUpCircle, BookOpen, CheckCheck, Download, FileText, Layers, Network, Plus, ScrollText, Search, SlidersHorizontal, Ticket, Trash2, UserCog, Users as UsersIcon, Zap } from 'lucide-react';
import api, { download, errMsg } from '../api.js';
import { Empty, SevBadge, Shell, SlaTimer, Stat, toast, useMeta, Modal, refreshMeta } from '../components/ui.jsx';
import { useLive } from '../ws.js';
import TicketDetail from '../components/TicketDetail.jsx';
import TicketTable from '../components/TicketTable.jsx';
import AlgoViz, { AlgoLog, HeapTree } from './AdminViz.jsx';
import AdminRules from './AdminRules.jsx';

const C = ['#6366f1', '#22d3ee', '#f59e0b', '#ef4444', '#10b981', '#a78bfa', '#f472b6'];
const axis = { stroke: '#64748b', fontSize: 11 };
const tip = { contentStyle: { background: '#ffffff', border: '1px solid #e2e8f0', borderRadius: 8, color: '#0f172a' }, cursor: { fill: 'rgba(99,102,241,.06)' } };

function Chart({ title, children, h = 240 }) {
  return (
    <div className="card">
      <div className="text-sm font-semibold mb-2">{title}</div>
      <div style={{ height: h }}><ResponsiveContainer width="100%" height="100%">{children}</ResponsiveContainer></div>
    </div>
  );
}

// ResponsiveContainer injects width/height into its direct child, so they must be forwarded to BarChart
const Bars = ({ data, color = C[0], layout, ...size }) => (
  <BarChart {...size} data={data} layout={layout} margin={{ left: layout ? 40 : 0 }}>
    <CartesianGrid stroke="#e2e8f0" vertical={false} />
    {layout ? <><XAxis type="number" {...axis} allowDecimals={false} /><YAxis type="category" dataKey="name" {...axis} width={110} /></> : <><XAxis dataKey="name" {...axis} /><YAxis {...axis} allowDecimals={false} /></>}
    <Tooltip {...tip} />
    <Bar dataKey="count" fill={color} radius={[4, 4, 0, 0]} />
  </BarChart>
);

function ReportCharts({ r }) {
  return (
    <div className="grid lg:grid-cols-2 gap-4">
      <Chart title="Incidents created vs resolved">
        <LineChart data={r.trend}><CartesianGrid stroke="#e2e8f0" /><XAxis dataKey="label" {...axis} /><YAxis {...axis} allowDecimals={false} /><Tooltip {...tip} /><Legend />
          <Line type="monotone" dataKey="created" stroke={C[0]} strokeWidth={2} dot={false} /><Line type="monotone" dataKey="resolved" stroke={C[4]} strokeWidth={2} dot={false} /></LineChart>
      </Chart>
      <Chart title="Incidents by severity"><Bars data={r.bySeverity} color={C[3]} /></Chart>
      <Chart title="Category-wise incidents"><Bars data={r.byCategory} color={C[1]} /></Chart>
      <Chart title="Service-wise incidents"><Bars data={r.byService} layout="vertical" color={C[5]} /></Chart>
      <Chart title="Engineer performance - tickets resolved">
        <BarChart data={r.engineers}><CartesianGrid stroke="#e2e8f0" vertical={false} /><XAxis dataKey="name" {...axis} /><YAxis {...axis} allowDecimals={false} /><Tooltip {...tip} /><Legend />
          <Bar dataKey="resolved" name="resolved" fill={C[4]} radius={[4, 4, 0, 0]} /><Bar dataKey="avgResolutionMin" name="avg resolution (min)" fill={C[2]} radius={[4, 4, 0, 0]} /></BarChart>
      </Chart>
      <Chart title="Engineer SLA compliance (%)">
        <BarChart data={r.engineers}><CartesianGrid stroke="#e2e8f0" vertical={false} /><XAxis dataKey="name" {...axis} /><YAxis {...axis} domain={[0, 100]} /><Tooltip {...tip} />
          <Bar dataKey="slaPct" name="SLA %" fill={C[0]} radius={[4, 4, 0, 0]} /></BarChart>
      </Chart>
    </div>
  );
}

// ------------------------------------------------------------------------------ demo console: watch a ticket travel through the pipeline
const Col = ({ n, title, sub, children }) => (
  <div className="card flex-1 min-w-[16rem]">
    <div className="text-xs text-indigo-600 font-bold">STEP {n}</div>
    <div className="font-semibold">{title}</div><div className="text-[11px] text-slate-500 mb-2">{sub}</div>
    <div className="space-y-1.5">{children}</div>
  </div>
);

function DemoConsole() {
  const [st, setSt] = useState({ timeScale: 1, paused: false, autoDispatch: true });
  const [heap, setHeap] = useState({ size: 0, items: [] });
  const [eng, setEng] = useState([]);
  const [done, setDone] = useState([]);
  const load = () => {
    api.get('/api/admin/settings').then((r) => setSt(r.data)).catch(() => {});
    api.get('/api/algo/heap').then((r) => setHeap(r.data)).catch(() => {});
    api.get('/api/admin/workloads').then((r) => setEng(r.data)).catch(() => {});
    api.get('/api/admin/incidents').then((r) => setDone(r.data.filter((i) => i.status === 'RESOLVED' || i.status === 'CLOSED').slice(0, 6))).catch(() => {});
  };
  useLive(['/topic/incidents', '/topic/tick'], load);
  const set = async (patch, msg) => { try { setSt((await api.post('/api/admin/settings', patch)).data); if (msg) toast(msg, 'ok'); } catch (e) { toast(errMsg(e), 'error'); } };
  const dispatch = async () => { try { const r = (await api.post('/api/admin/dispatch-next')).data; toast(`${r.code}: heap extract-max → greedy → ${r.engineer}'s queue`, 'ok'); load(); } catch (e) { toast(errMsg(e), 'warn'); } };
  const ticket = async (n = 1) => { try { await api.post('/api/admin/seed', null, { params: { n } }); load(); } catch (e) { toast(errMsg(e), 'error'); } };
  const alert = () => api.post('/api/monitoring/generate').then(() => toast('Monitoring alert generated - forward it from /monitoring (or enable auto-forward)', 'info')).catch((e) => toast(errMsg(e), 'error'));
  return (
    <div className="space-y-4">
      <div className="card space-y-4">
        <div className="grid md:grid-cols-4 gap-4">
          <div>
            <div className="label">1 · Dispatch mode</div>
            <div className="flex gap-1">
              <button className={`btn ${st.autoDispatch ? 'btn-primary' : ''}`} onClick={() => set({ autoDispatch: true })}>Automatic</button>
              <button className={`btn ${!st.autoDispatch ? 'btn-primary' : ''}`} onClick={() => set({ autoDispatch: false }, 'Manual step mode: new tickets now wait in the heap')}>Manual step</button>
            </div>
            <button className="btn btn-ok mt-2" disabled={heap.size === 0} onClick={dispatch}>▶ Dispatch next {heap.items[0] ? `(${heap.items[0].code})` : ''}</button>
          </div>
          <div>
            <div className="label">2 · SLA clock</div>
            <div className="flex gap-2 items-center">
              <button className={`btn ${st.paused ? 'btn-danger' : ''}`} onClick={() => set({ paused: !st.paused }, st.paused ? 'SLA clock running' : 'SLA clock frozen - nothing can breach')}>{st.paused ? '▶ Resume clock' : '⏸ Pause clock'}</button>
              <select className="input w-auto" value={st.timeScale} onChange={(e) => set({ timeScale: Number(e.target.value) })}>
                {[1, 2, 5, 10, 30, 60].map((x) => <option key={x} value={x}>{x}× speed</option>)}
              </select>
            </div>
          </div>
          <div>
            <div className="label">3 · Assignment strategy</div>
            <select className="input" value={st.strategy || 'SMART'} onChange={(e) => set({ strategy: e.target.value }, 'Assignment strategy changed')}>
              <option value="SMART">Smart score (greedy)</option><option value="SPARE_CAPACITY">Most spare capacity</option><option value="ROUND_ROBIN">Round robin</option>
            </select>
            <div className="text-[11px] text-slate-500 mt-1">Who receives the next ticket. The heap order is unchanged. Compare them in Algorithm visualization → Routing comparison.</div>
          </div>
          <div>
            <div className="label">4 · Create work</div>
            <div className="flex flex-wrap gap-2">
              <button className="btn btn-primary" onClick={() => ticket(1)}><Zap size={14} /> +1 ticket</button>
              <button className="btn" onClick={() => ticket(15)}>+15 tickets</button>
              <button className="btn" onClick={alert}>+ monitoring alert</button>
            </div>
          </div>
        </div>
      </div>

      <div className="flex flex-col lg:flex-row gap-3 items-stretch">
        <Col n="1" title="Global heap" sub="unassigned · max-heap by priority score">
          {heap.items.slice(0, 8).map((i) => (
            <div key={i.id} className={`flex items-center justify-between text-sm font-mono border rounded px-2 py-1 slidein ${i.index === 0 ? 'border-fuchsia-400 bg-fuchsia-500/10' : 'border-slate-200'}`}>
              <span>{i.index === 0 && '★ '}{i.code}</span><span className="flex gap-2 items-center"><SevBadge s={i.severity} /><span className="text-xs text-slate-600">{Math.round(i.score)}</span></span>
            </div>))}
          {heap.items.length === 0 && <Empty>empty</Empty>}
          {heap.size > 8 && <div className="text-xs text-slate-500">+{heap.size - 8} more</div>}
        </Col>
        <Col n="2" title="Engineer priority queues" sub="after greedy assignment">
          {eng.map((e) => (
            <div key={e.id} className="text-sm border border-slate-200 rounded px-2 py-1">
              <div className="flex justify-between"><b>{e.name}{e.senior ? ' ★' : ''}</b><span className="text-[11px] text-slate-500">{e.load}/{e.capacity}</span></div>
              <div className="flex flex-wrap gap-1 mt-0.5">{e.queue.map((q) => <span key={q.id} className="badge bg-indigo-500/20 text-indigo-800 font-mono slidein">{q.code}</span>)}{e.queue.length === 0 && <span className="text-slate-400 text-xs">empty</span>}</div>
            </div>))}
        </Col>
        <Col n="3" title="In progress" sub="Queue[0] pulled when the engineer is free">
          {eng.map((e) => (
            <div key={e.id} className="flex justify-between text-sm border border-slate-200 rounded px-2 py-1">
              <span>{e.name}</span>{e.inProgress ? <span className="font-mono text-cyan-700">{e.inProgress.code} <SlaTimer inc={e.inProgress} /></span> : <span className="text-slate-400">idle</span>}
            </div>))}
        </Col>
        <Col n="4" title="Resolved / closed" sub="latest completed">
          {done.map((i) => <div key={i.id} className="text-sm font-mono border border-slate-200 rounded px-2 py-1 text-emerald-700">{i.code} <span className="text-slate-500 text-xs">{i.assignedEngineerName}</span></div>)}
          {done.length === 0 && <Empty>nothing yet</Empty>}
        </Col>
      </div>

      <AlgoLog limit={10} />
    </div>
  );
}

// ------------------------------------------------------------------------------ all incidents
function Incidents() {
  const [tickets, setTickets] = useState([]);
  const [openId, setOpenId] = useState(null);
  useLive(['/topic/incidents', '/topic/tick'], () => api.get('/api/admin/incidents').then((r) => setTickets(r.data)).catch(() => {}));
  const act = async (p, ok) => { try { await api.post(p); toast(ok, 'ok'); } catch (e) { toast(errMsg(e), 'error'); } };
  return (
    <>
      <TicketTable showScore tickets={tickets} onOpen={setOpenId} actions={(t) => (
        <>
          {['UNASSIGNED', 'QUEUED', 'IN_PROGRESS'].includes(t.status) && <button className="btn text-xs" onClick={() => act(`/api/agent/incidents/${t.id}/escalate`, `${t.code} escalated`)}><ArrowUpCircle size={12} /></button>}
          {['UNASSIGNED', 'QUEUED', 'IN_PROGRESS'].includes(t.status) && !t.slaBreached && <button className="btn text-xs" title="Demo: fast-forward this ticket's SLA to breach" onClick={() => act(`/api/admin/incidents/${t.id}/force-breach`, `${t.code}: SLA fast-forwarded - escalation fired`)}><Zap size={12} /> Force breach</button>}
          {t.status === 'IN_PROGRESS' && <button className="btn btn-ok text-xs" onClick={() => act(`/api/admin/incidents/${t.id}/resolve`, `${t.code} resolved`)}>Resolve</button>}
          {t.status === 'RESOLVED' && <button className="btn text-xs" onClick={() => act(`/api/agent/incidents/${t.id}/close`, `${t.code} closed`)}><CheckCheck size={12} /></button>}
        </>
      )} />
      {openId && <TicketDetail id={openId} onClose={() => setOpenId(null)} />}
    </>
  );
}

// ------------------------------------------------------------------------------ global heap (summary view; full lab is in Algorithms)
function GlobalHeap() {
  const [h, setH] = useState({ size: 0, items: [] });
  useLive(['/topic/incidents', '/topic/tick'], () => api.get('/api/algo/heap').then((r) => setH(r.data)).catch(() => {}));
  return (
    <div className="grid lg:grid-cols-2 gap-4">
      <div className="card"><div className="h2 mb-2">Global priority heap <span className="text-sm text-slate-500">({h.size} unassigned)</span></div><HeapTree items={h.items} width={620} /></div>
      <div className="card p-0 overflow-x-auto">
        <table className="w-full"><thead><tr>{['#', 'Ticket', 'Sev', 'Service', 'Score'].map((x) => <th className="th" key={x}>{x}</th>)}</tr></thead>
          <tbody>{h.items.map((i) => <tr key={i.id}><td className="td font-mono text-slate-500">{i.index}</td><td className="td font-mono text-indigo-700">{i.code}</td><td className="td"><SevBadge s={i.severity} /></td><td className="td">{i.service}</td><td className="td font-mono">{i.score}</td></tr>)}</tbody></table>
        {h.items.length === 0 && <Empty>Heap is empty - everything is already assigned.</Empty>}
      </div>
    </div>
  );
}

// ------------------------------------------------------------------------------ engineer workloads
function Workloads() {
  const [w, setW] = useState([]);
  useLive(['/topic/incidents', '/topic/tick'], () => api.get('/api/admin/workloads').then((r) => setW(r.data)).catch(() => {}));
  return (
    <div className="grid md:grid-cols-2 xl:grid-cols-3 gap-4">
      {w.map((e) => {
        const pct = Math.min(100, (e.load / e.capacity) * 100);
        return (
          <div key={e.id} className="card">
            <div className="flex justify-between items-center"><b>{e.name}</b>
              <span className="flex gap-1">{e.senior && <span className="badge bg-amber-500/20 text-amber-700">senior</span>}<span className={`badge ${e.available ? 'bg-emerald-500/20 text-emerald-700' : 'bg-slate-200 text-slate-700'}`}>{e.available ? 'available' : 'away'}</span></span></div>
            <div className="text-xs text-slate-500">{e.skills.join(', ')} · {e.experienceYears} yrs</div>
            <div className="mt-3 h-2 rounded bg-slate-100 overflow-hidden"><div className={`h-full ${pct >= 100 ? 'bg-red-500' : pct >= 70 ? 'bg-amber-500' : 'bg-emerald-500'}`} style={{ width: `${pct}%` }} /></div>
            <div className="text-xs text-slate-600 mt-1">{e.load}/{e.capacity} tickets {pct >= 100 && <span className="text-red-600 font-semibold">· OVERLOADED</span>}</div>
            <div className="mt-3 text-sm">
              <div className="text-xs text-cyan-600">In progress</div>{e.inProgress ? <span className="font-mono">{e.inProgress.code}</span> : <span className="text-slate-400">—</span>}
              <div className="text-xs text-indigo-600 mt-2">Queue</div>
              <div className="flex flex-wrap gap-1">{e.queue.map((q) => <span key={q.id} className="badge bg-slate-100 font-mono">{q.code}</span>)}{e.queue.length === 0 && <span className="text-slate-400">—</span>}</div>
            </div>
          </div>
        );
      })}
    </div>
  );
}

// ------------------------------------------------------------------------------ users
function Users({ meta }) {
  const [users, setUsers] = useState([]);
  const [form, setForm] = useState(null);
  const load = () => api.get('/api/admin/users').then((r) => setUsers(r.data));
  useEffect(() => { load(); }, []);
  const blank = { username: '', password: '', fullName: '', role: 'CUSTOMER', skills: 'PAYMENTS', experienceYears: 3, maxCapacity: 5, senior: false };
  const save = async (e) => {
    e.preventDefault();
    try {
      await api.post('/api/admin/users', { ...form, experienceYears: Number(form.experienceYears), maxCapacity: Number(form.maxCapacity) });
      toast('User created', 'ok'); setForm(null); load();
    } catch (er) { toast(errMsg(er), 'error'); }
  };
  const patch = async (u, body) => { try { await api.put(`/api/admin/users/${u.id}`, body); load(); } catch (e) { toast(errMsg(e), 'error'); } };
  const f = (k) => ({ value: form[k], onChange: (e) => setForm({ ...form, [k]: e.target.type === 'checkbox' ? e.target.checked : e.target.value }) });
  return (
    <div className="space-y-3">
      <button className="btn btn-primary" onClick={() => setForm(blank)}><Plus size={14} /> New user</button>
      <div className="card p-0 overflow-x-auto">
        <table className="w-full"><thead><tr>{['User', 'Role', 'Details', 'Active', ''].map((h) => <th className="th" key={h}>{h}</th>)}</tr></thead>
          <tbody>{users.map((u) => (
            <tr key={u.id}>
              <td className="td"><div className="font-medium">{u.fullName}</div><div className="text-xs text-slate-500">{u.username}</div></td>
              <td className="td"><span className="badge bg-slate-100">{u.role}</span></td>
              <td className="td text-xs text-slate-600">
                {u.role === 'ENGINEER' && `${u.skills} · ${u.experienceYears}y · cap ${u.maxCapacity}${u.senior ? ' · senior' : ''}`}
                {u.role === 'CUSTOMER' && `${u.accountNo} · ${u.branch}`}
              </td>
              <td className="td"><input type="checkbox" checked={u.active} onChange={(e) => patch(u, { active: e.target.checked })} /></td>
              <td className="td text-right">
                {u.role === 'ENGINEER' && <button className="btn text-xs" onClick={() => patch(u, { available: !u.available })}>{u.available ? 'Mark away' : 'Mark available'}</button>}
              </td>
            </tr>))}</tbody></table>
      </div>
      {form && (
        <Modal title="Create user" onClose={() => setForm(null)}>
          <form onSubmit={save} className="grid grid-cols-2 gap-3">
            <div><label className="label">Username</label><input className="input" required {...f('username')} /></div>
            <div><label className="label">Password</label><input className="input" type="password" required {...f('password')} /></div>
            <div><label className="label">Full name</label><input className="input" required {...f('fullName')} /></div>
            <div><label className="label">Role</label><select className="input" {...f('role')}>{['ADMIN', 'SUPPORT_AGENT', 'ENGINEER', 'CUSTOMER'].map((r) => <option key={r}>{r}</option>)}</select></div>
            {form.role === 'ENGINEER' && (
              <>
                <div className="col-span-2"><label className="label">Skills (comma separated teams: {meta?.teams.join(', ')})</label><input className="input" {...f('skills')} /></div>
                <div><label className="label">Experience (years)</label><input className="input" type="number" {...f('experienceYears')} /></div>
                <div><label className="label">Queue capacity</label><input className="input" type="number" {...f('maxCapacity')} /></div>
                <label className="flex items-center gap-2 text-sm"><input type="checkbox" checked={form.senior} onChange={(e) => setForm({ ...form, senior: e.target.checked })} /> Senior engineer (escalation target)</label>
              </>
            )}
            <div className="col-span-2"><button className="btn btn-primary">Create</button></div>
          </form>
        </Modal>
      )}
    </div>
  );
}

// ------------------------------------------------------------------------------ knowledge base (trie search + management)
function Knowledge() {
  const [q, setQ] = useState('');
  const [items, setItems] = useState([]);
  const [open, setOpen] = useState(null);
  const [form, setForm] = useState(null);
  const load = () => api.get('/api/knowledge', { params: { q } }).then((r) => setItems(r.data)).catch(() => {});
  useEffect(() => { const t = setTimeout(load, 150); return () => clearTimeout(t); /* eslint-disable-next-line */ }, [q]);
  const save = async (e) => {
    e.preventDefault();
    try { await api.post('/api/admin/knowledge', form); setForm(null); load(); toast('Article saved & trie re-indexed', 'ok'); } catch (er) { toast(errMsg(er), 'error'); }
  };
  const del = async (a) => { await api.delete(`/api/admin/knowledge/${a.id}`); load(); };
  return (
    <div className="space-y-3">
      <div className="flex gap-2">
        <div className="relative flex-1"><Search size={14} className="absolute left-3 top-3 text-slate-500" /><input className="input pl-8" placeholder="Trie prefix search: try “upi”, “data”, “vpn”…" value={q} onChange={(e) => setQ(e.target.value)} /></div>
        <button className="btn btn-primary" onClick={() => setForm({ title: '', category: 'Payments', tags: '', content: '' })}><Plus size={14} /> Article</button>
      </div>
      <div className="grid md:grid-cols-2 gap-2">
        {items.map((a) => (
          <div key={a.id} className="card py-3">
            <div className="flex justify-between"><button className="font-semibold text-left hover:text-indigo-700" onClick={() => setOpen(open === a.id ? null : a.id)}><BookOpen size={14} className="inline mr-1 text-indigo-600" />{a.title}</button>
              <button className="text-slate-400 hover:text-red-600" onClick={() => del(a)}><Trash2 size={14} /></button></div>
            <div className="text-xs text-slate-500">{a.category} · {a.tags}</div>
            {open === a.id && <pre className="text-sm text-slate-700 whitespace-pre-wrap mt-2 font-sans">{a.content}</pre>}
          </div>
        ))}
      </div>
      {items.length === 0 && <Empty>No article matches “{q}”.</Empty>}
      {form && (
        <Modal title="New knowledge article" onClose={() => setForm(null)}>
          <form onSubmit={save} className="space-y-3">
            <div><label className="label">Title</label><input className="input" required value={form.title} onChange={(e) => setForm({ ...form, title: e.target.value })} /></div>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="label">Category</label><input className="input" value={form.category} onChange={(e) => setForm({ ...form, category: e.target.value })} /></div>
              <div><label className="label">Tags</label><input className="input" value={form.tags} onChange={(e) => setForm({ ...form, tags: e.target.value })} /></div>
            </div>
            <div><label className="label">Resolution steps</label><textarea rows={5} className="input" value={form.content} onChange={(e) => setForm({ ...form, content: e.target.value })} /></div>
            <button className="btn btn-primary">Save</button>
          </form>
        </Modal>
      )}
    </div>
  );
}

// ------------------------------------------------------------------------------ reports
function Reports() {
  const [period, setPeriod] = useState('weekly');
  const [r, setR] = useState(null);
  const [live, setLive] = useState(null);
  useLive(['/topic/incidents'], () => {
    api.get(`/api/admin/reports/${period}`).then((x) => setR(x.data)).catch(() => {});
    api.get('/api/admin/analytics', { params: { period } }).then((x) => setLive(x.data.live)).catch(() => {});
  }, [period]);
  const dl = (fmt) => download(`/api/admin/reports/${period}/export?format=${fmt}`, `smartdesk-${period}-report.${fmt}`).catch((e) => toast(errMsg(e), 'error'));
  return (
    <div className="space-y-4">
      <div className="flex flex-wrap gap-2 items-center">
        {['daily', 'weekly', 'monthly'].map((p) => <button key={p} className={`btn ${period === p ? 'btn-primary' : ''}`} onClick={() => setPeriod(p)}>{p[0].toUpperCase() + p.slice(1)}</button>)}
        <div className="ml-auto flex gap-2"><button className="btn" onClick={() => dl('pdf')}><Download size={14} /> PDF</button><button className="btn" onClick={() => dl('xlsx')}><Download size={14} /> Excel</button></div>
      </div>
      {live && (
        <div className="grid grid-cols-3 gap-3">
          <Stat label="In global heap" value={live.heap} tone="text-fuchsia-700" sub="unassigned" />
          <Stat label="In engineer queues" value={live.queued} tone="text-indigo-700" />
          <Stat label="In progress" value={live.inProgress} tone="text-cyan-700" />
        </div>
      )}
      {r && (
        <>
          <div className="grid grid-cols-2 md:grid-cols-5 gap-3">
            <Stat label="Total" value={r.total} /><Stat label="Resolved" value={r.resolved} tone="text-emerald-700" /><Stat label="Open" value={r.open} tone="text-cyan-700" />
            <Stat label="SLA compliance" value={`${r.slaCompliancePct}%`} tone={r.slaCompliancePct >= 90 ? 'text-emerald-700' : 'text-amber-700'} /><Stat label="Avg resolution" value={`${r.avgResolutionMin} min`} sub={`${r.breached} breached`} />
          </div>
          <ReportCharts r={r} />
        </>
      )}
    </div>
  );
}

const NAV = [
  { id: 'demo', label: 'Operations console', icon: SlidersHorizontal },
  { id: 'incidents', label: 'All incidents', icon: Ticket }, { id: 'heap', label: 'Global priority heap', icon: Layers },
  { id: 'workloads', label: 'Engineer workloads', icon: UserCog }, { id: 'algo', label: 'Algorithm visualization', icon: Network },
  { id: 'rules', label: 'Business rules', icon: Zap }, { id: 'knowledge', label: 'Knowledge base', icon: BookOpen }, { id: 'users', label: 'Users', icon: UsersIcon },
  { id: 'reports', label: 'Reports & analytics', icon: FileText }, { id: 'log', label: 'Algorithm log', icon: ScrollText },
];

export default function AdminPortal() {
  const meta = useMeta();
  const [tab, setTab] = useState('demo');
  return (
    <Shell title="Admin Portal" nav={{ items: NAV, value: tab, onChange: setTab }}>
      {tab === 'demo' && <DemoConsole />}
      {tab === 'incidents' && <Incidents />}
      {tab === 'heap' && <GlobalHeap />}
      {tab === 'workloads' && <Workloads />}
      {tab === 'algo' && <AlgoViz meta={meta} />}
      {tab === 'rules' && <AdminRules />}
      {tab === 'knowledge' && <Knowledge />}
      {tab === 'users' && <Users meta={meta} />}
      {tab === 'reports' && <Reports />}
      {tab === 'log' && <AlgoLog limit={100} />}
    </Shell>
  );
}
