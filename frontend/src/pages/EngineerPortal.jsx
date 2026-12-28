import { useState } from 'react';
import { ArrowDown, CheckCircle2, Clock, Cpu, Flame, Play, ArrowUpCircle } from 'lucide-react';
import api, { errMsg } from '../api.js';
import { Empty, Shell, SevBadge, SlaTimer, toast } from '../components/ui.jsx';
import { useLive } from '../ws.js';
import TicketDetail from '../components/TicketDetail.jsx';
import { DpResult } from './AdminViz.jsx';

function Card({ t, children, onOpen }) {
  return (
    <div className="border border-slate-200 rounded-lg p-3 bg-slate-50/60 hover:border-slate-400 transition slidein">
      <div className="flex items-center justify-between cursor-pointer" onClick={() => onOpen(t.id)}>
        <span className="font-mono text-indigo-700 text-sm">{t.code}</span>
        <span className="flex items-center gap-2"><SevBadge s={t.severity} /><SlaTimer inc={t} /></span>
      </div>
      <div className="text-sm mt-1 cursor-pointer" onClick={() => onOpen(t.id)}>{t.title}</div>
      <div className="text-[11px] text-slate-500 mt-1 flex gap-3">
        <span>{t.service}</span><span><Clock size={10} className="inline" /> ~{t.estMinutes} min</span>
        {t.escalationLevel > 0 && <span className="text-red-600"><Flame size={10} className="inline" /> escalated</span>}
      </div>
      {children}
    </div>
  );
}

export default function EngineerPortal() {
  const [b, setB] = useState(null);
  const [openId, setOpenId] = useState(null);
  const [dp, setDp] = useState(null);
  const [minutes, setMinutes] = useState('');

  const load = () => api.get('/api/engineer/board').then((r) => { setB(r.data); setMinutes((m) => (m === '' ? r.data.shiftMinutesLeft : m)); }).catch((e) => toast(errMsg(e), 'error'));
  useLive(['/topic/incidents', '/topic/tick'], load);

  const resolve = async (t) => {
    try { await api.post(`/api/engineer/incidents/${t.id}/resolve`); toast(`${t.code} resolved - next ticket pulled from your queue`, 'ok'); load(); } catch (e) { toast(errMsg(e), 'error'); }
  };
  const escalate = async (t) => {
    try { await api.post(`/api/engineer/incidents/${t.id}/escalate`, { reason: 'Engineer requested senior help' }); toast('Escalated to a senior engineer', 'warn'); load(); } catch (e) { toast(errMsg(e), 'error'); }
  };
  const toggle = async () => {
    try { await api.post('/api/engineer/availability', { available: !b.available }); load(); } catch (e) { toast(errMsg(e), 'error'); }
  };
  const optimize = async () => {
    try { setDp((await api.get('/api/engineer/optimize', { params: { minutes: Number(minutes) } })).data); } catch (e) { toast(errMsg(e), 'error'); }
  };

  if (!b) return <Shell title="Engineer Portal"><div className="text-slate-500">Loading…</div></Shell>;
  return (
    <Shell title={`Engineer Portal · ${b.name}`} right={
      <button className={`btn ${b.available ? 'btn-ok' : ''}`} onClick={toggle}>{b.available ? 'Available' : 'Unavailable'}</button>}>
      <div className="flex flex-wrap items-center gap-3 mb-4 text-sm text-slate-600">
        <span>Skills: <b className="text-slate-800">{b.skills.join(', ')}</b></span>
        <span>Experience: <b className="text-slate-800">{b.experienceYears} yrs{b.senior ? ' (senior)' : ''}</b></span>
        <span>Load: <b className="text-slate-800">{b.load}/{b.capacity}</b></span>
      </div>

      <div className="grid md:grid-cols-3 gap-4">
        <section className="card space-y-3">
          <div className="h2 flex items-center gap-2"><Play size={16} className="text-cyan-600" /> In Progress</div>
          {b.inProgress ? (
            <Card t={b.inProgress} onOpen={setOpenId}>
              <div className="flex gap-2 mt-3">
                <button className="btn btn-ok" onClick={() => resolve(b.inProgress)}><CheckCircle2 size={14} /> Resolve</button>
                <button className="btn" onClick={() => escalate(b.inProgress)}><ArrowUpCircle size={14} /> Need senior help</button>
              </div>
              <div className="text-[11px] text-slate-500 mt-2 flex items-center gap-1"><ArrowDown size={10} /> on Resolve: Completed → Queue[0] → In Progress</div>
            </Card>
          ) : <Empty>Idle - nothing in progress</Empty>}
        </section>

        <section className="card space-y-3">
          <div className="h2">Queue <span className="text-sm text-slate-500">({b.queue.length}) · priority queue order</span></div>
          {b.queue.map((t, i) => (
            <Card key={t.id} t={t} onOpen={setOpenId}>
              <div className="text-[11px] text-slate-500 mt-1">Position {i + 1} · priority score <span className="font-mono text-slate-700">{t.score}</span></div>
            </Card>
          ))}
          {b.queue.length === 0 && <Empty>Queue is empty</Empty>}
        </section>

        <section className="card space-y-3">
          <div className="h2">Completed <span className="text-sm text-slate-500">({b.completed.length})</span></div>
          <div className="space-y-2 max-h-[32rem] overflow-y-auto">
            {b.completed.map((t) => (
              <div key={t.id} className="border border-slate-200 rounded-lg p-3 text-sm cursor-pointer" onClick={() => setOpenId(t.id)}>
                <span className="font-mono text-emerald-700">{t.code}</span> {t.title}
                <div className="text-[11px] text-slate-500">resolved in {t.resolutionMin} min (SLA {t.slaTargetMin})</div>
              </div>
            ))}
            {b.completed.length === 0 && <Empty>Nothing completed yet</Empty>}
          </div>
        </section>
      </div>

      <section className="card mt-4">
        <div className="h2 flex items-center gap-2"><Cpu size={16} className="text-indigo-600" /> Shift optimiser <span className="text-xs font-normal text-slate-500">Dynamic Programming (0/1 knapsack)</span></div>
        <p className="text-sm text-slate-600 mt-1">Which combination of your queued tickets finishes the most work without exceeding the minutes left in your shift?</p>
        <div className="flex items-end gap-3 mt-3">
          <div><label className="label">Minutes left in shift</label><input className="input w-40" type="number" value={minutes} onChange={(e) => setMinutes(e.target.value)} /></div>
          <button className="btn btn-primary" onClick={optimize}>Optimise my queue</button>
        </div>
        {dp && <div className="mt-4"><DpResult r={dp} capacity={Number(minutes)} /></div>}
      </section>

      {openId && <TicketDetail id={openId} onClose={() => setOpenId(null)} />}
    </Shell>
  );
}
