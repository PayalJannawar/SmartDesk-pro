import { useEffect, useState } from 'react';
import { Link2, Send } from 'lucide-react';
import api, { errMsg } from '../api.js';
import { useAuth } from '../auth.jsx';
import { useTopic } from '../ws.js';
import { Modal, SevBadge, SlaTimer, Spinner, ZdPriority, ZdStatus, toast, fmtDateTime } from './ui.jsx';
import ChatPanel from './ChatPanel.jsx';

const dot = {
  CREATED: 'bg-sky-400', PREDICTED: 'bg-violet-400', HEAP_INSERT: 'bg-fuchsia-400', ASSIGNED: 'bg-indigo-400', STARTED: 'bg-cyan-400',
  RESOLVED: 'bg-emerald-400', CLOSED: 'bg-slate-400', ESCALATED: 'bg-red-500', REASSIGN: 'bg-orange-400', SLA_WARNING: 'bg-amber-400',
  UPDATED: 'bg-slate-300', NOTE: 'bg-yellow-300',
};

const STAGE = { UNASSIGNED: 2, QUEUED: 3, IN_PROGRESS: 4, RESOLVED: 5, CLOSED: 6 };
const STAFF_STEPS = ['Created', 'Predicted', 'Global heap', 'Greedy → engineer queue', 'In progress', 'Resolved', 'Closed'];

/** Where is the ticket in the pipeline right now? Updates live as the heap / greedy / queues move it. */
function Journey({ status, staff }) {
  const at = STAGE[status] ?? 0;
  const steps = staff ? STAFF_STEPS : ['Submitted', 'Queued for an engineer', 'Engineer assigned', 'Being worked on', 'Resolved'];
  const cur = staff ? at : { UNASSIGNED: 1, QUEUED: 2, IN_PROGRESS: 3, RESOLVED: 4, CLOSED: 4 }[status] ?? 0;
  const closed = status === 'CLOSED' || (!staff && status === 'RESOLVED');
  return (
    <ol className="flex items-start">
      {steps.map((s, k) => {
        const done = k < cur || closed, now = k === cur && !closed;
        return (
          <li key={s} className="flex-1 flex flex-col items-center text-center relative">
            {k > 0 && <span className={`absolute top-3 right-1/2 w-full h-0.5 ${done || now ? 'bg-indigo-500' : 'bg-slate-200'}`} />}
            <span className={`relative z-10 w-6 h-6 rounded-full text-[11px] flex items-center justify-center font-bold ${done ? 'bg-indigo-500 text-white' : now ? 'bg-cyan-400 text-slate-900 animate-pulse ring-4 ring-cyan-400/30' : 'bg-slate-100 text-slate-500'}`}>{done ? '✓' : k + 1}</span>
            <span className={`text-[10px] mt-1 leading-tight ${now ? 'text-cyan-700 font-semibold' : done ? 'text-slate-700' : 'text-slate-400'}`}>{s}</span>
          </li>
        );
      })}
    </ol>
  );
}

/** Ticket drawer: details, full lifecycle timeline (audit trail of the algorithms), LCS similar incidents, notes, chat. */
export default function TicketDetail({ id, onClose }) {
  const { user } = useAuth();
  const staff = user.role !== 'CUSTOMER';
  const canChat = user.role === 'CUSTOMER' || user.role === 'SUPPORT_AGENT' || user.role === 'ADMIN';
  const [d, setD] = useState(null);
  const [similar, setSimilar] = useState([]);
  const [note, setNote] = useState('');

  const load = () => {
    api.get(`/api/incidents/${id}`).then((r) => setD(r.data)).catch((e) => toast(errMsg(e), 'error'));
    if (staff) api.get(`/api/incidents/${id}/similar`).then((r) => setSimilar(r.data)).catch(() => {});
  };
  useEffect(() => { load(); const t = setInterval(load, 4000); return () => clearInterval(t); }, [id]);
  useTopic('/topic/incidents', () => load());

  const addNote = async (e) => {
    e.preventDefault();
    if (!note.trim()) return;
    try { await api.post(`/api/incidents/${id}/notes`, { text: note }); setNote(''); load(); } catch (er) { toast(errMsg(er), 'error'); }
  };

  const i = d?.incident;
  return (
    <Modal wide title={i ? `${i.code} · ${i.title}` : 'Ticket'} onClose={onClose}>
      {!d ? <Spinner /> : (
        <div className="grid md:grid-cols-2 gap-5">
          <div className="space-y-4">
            <Journey status={i.status} staff={staff} />
            <div className="flex flex-wrap gap-2 items-center">
              <ZdStatus t={i} /> <ZdPriority t={i} /> <SevBadge s={i.severity} /> <SlaTimer inc={i} />
              {i.escalationLevel > 0 && <span className="badge bg-red-500/20 text-red-700">Escalation L{i.escalationLevel}</span>}
            </div>
            <p className="text-sm text-slate-700 whitespace-pre-wrap">{i.description}</p>
            <dl className="grid grid-cols-2 gap-x-4 gap-y-2 text-sm">
              {[['Type', i.ticketType], ['Tags', i.tags ? i.tags.split(' ').map((x) => '#' + x).join(' ') : null], ['Category', i.category], ['Service', i.service], ['Application', i.application], ['Location', i.location],
                ['SLA target', `${i.slaTargetMin} min`], ['Team', staff ? i.team : null], ['Customer', i.customerName],
                ['Engineer', i.assignedEngineerName], ['Source', i.source], ['Created', fmtDateTime(i.createdAt)],
                ['Priority score', staff && user.role !== 'CUSTOMER' ? Math.round(i.priorityScore) : null]].filter((x) => x[1] !== null && x[1] !== undefined && x[1] !== '').map(([k, v]) => (
                <div key={k}><dt className="text-xs text-slate-500">{k}</dt><dd>{v}</dd></div>
              ))}
            </dl>
            {d.attachments.length > 0 && (
              <div className="text-sm">
                <div className="text-xs text-slate-500 mb-1">Attachments</div>
                {d.attachments.map((a) => <a key={a.id} className="block text-indigo-600 underline" href={`/api/files/${a.storedName}`} target="_blank" rel="noreferrer">📎 {a.fileName}</a>)}
              </div>
            )}
            {staff && similar.length > 0 && (
              <div>
                <div className="text-xs uppercase text-slate-500 mb-1 flex items-center gap-1"><Link2 size={12} /> Similar incidents (LCS)</div>
                {similar.map((s) => (
                  <div key={s.id} className="flex items-center justify-between text-sm border-b border-slate-200 py-1.5">
                    <div><span className="font-mono text-indigo-700">{s.code}</span> {s.title}
                      <div className="text-[11px] text-slate-500">common words: {s.commonWords.join(', ') || '—'}</div></div>
                    <span className="badge bg-emerald-500/20 text-emerald-700">{s.score}% match</span>
                  </div>
                ))}
              </div>
            )}
            {canChat && <ChatPanel incidentId={id} />}
          </div>

          <div>
            <div className="text-xs uppercase text-slate-500 mb-2">Lifecycle timeline</div>
            <ol className="relative border-l border-slate-300 ml-2 space-y-3 max-h-[28rem] overflow-y-auto pr-2">
              {d.history.map((h) => (
                <li key={h.id} className="ml-4">
                  <span className={`absolute -left-1.5 mt-1.5 w-3 h-3 rounded-full ${dot[h.type] || 'bg-slate-500'}`} />
                  <div className="text-[11px] text-slate-500 font-mono">{h.type} · {h.actor} · {fmtDateTime(h.createdAt)}</div>
                  <div className="text-sm">{h.message}</div>
                </li>
              ))}
            </ol>
            {staff && (
              <form onSubmit={addNote} className="flex gap-2 mt-3">
                <input className="input" placeholder="Add internal note…" value={note} onChange={(e) => setNote(e.target.value)} />
                <button className="btn btn-primary" type="submit"><Send size={14} /></button>
              </form>
            )}
          </div>
        </div>
      )}
    </Modal>
  );
}
