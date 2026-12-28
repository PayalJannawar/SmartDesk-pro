import { useMemo, useState } from 'react';
import { Search } from 'lucide-react';
import { Empty, SevBadge, SlaTimer, ZdPriority, ZdStatus } from './ui.jsx';

/** Filterable live ticket table used by the Agent and Admin portals. `actions(ticket)` renders the per-row buttons. */
export default function TicketTable({ tickets, onOpen, actions, showScore }) {
  const [q, setQ] = useState('');
  const [status, setStatus] = useState('ALL');
  const [sev, setSev] = useState('ALL');

  const rows = useMemo(() => tickets.filter((t) =>
    (status === 'ALL' || (t.zdStatus || t.status) === status) && (sev === 'ALL' || String(t.severity) === sev) &&
    (!q || `${t.code} ${t.title} ${t.service} ${t.customerName || ''} ${t.assignedEngineerName || ''}`.toLowerCase().includes(q.toLowerCase()))), [tickets, q, status, sev]);

  return (
    <div className="card p-0">
      <div className="flex flex-wrap gap-2 p-3 border-b border-slate-200">
        <div className="relative flex-1 min-w-[12rem]">
          <Search size={14} className="absolute left-3 top-3 text-slate-500" />
          <input className="input pl-8" placeholder="Search ticket, title, service, customer, engineer…" value={q} onChange={(e) => setQ(e.target.value)} />
        </div>
        <select className="input w-auto" value={status} onChange={(e) => setStatus(e.target.value)}>
          {['ALL', 'New', 'Open', 'Pending', 'On-hold', 'Solved', 'Closed'].map((s) => <option key={s}>{s}</option>)}
        </select>
        <select className="input w-auto" value={sev} onChange={(e) => setSev(e.target.value)}>
          {['ALL', '1', '2', '3', '4'].map((s) => <option key={s} value={s}>{s === 'ALL' ? 'All severities' : `Sev-${s}`}</option>)}
        </select>
      </div>
      <div className="overflow-x-auto">
        <table className="w-full">
          <thead>
            <tr>
              {['Ticket', 'Title', 'Service', 'Priority', 'Status', 'Engineer', 'SLA', ...(showScore ? ['Score'] : []), ''].map((h) => <th className="th" key={h}>{h}</th>)}
            </tr>
          </thead>
          <tbody>
            {rows.map((t) => (
              <tr key={t.id} className="hover:bg-slate-100/40">
                <td className="td font-mono text-indigo-700 cursor-pointer" onClick={() => onOpen(t.id)}>{t.code}</td>
                <td className="td max-w-xs cursor-pointer" onClick={() => onOpen(t.id)}>
                  {t.title}
                  {t.escalationLevel > 0 && <span className="badge bg-red-500/20 text-red-700 ml-2">ESC L{t.escalationLevel}</span>}
                  <div className="text-[11px] text-slate-500">{t.ticketType ? `${t.ticketType} · ` : ''}{t.customerName || t.source}{t.tags ? ` · #${t.tags.split(' ').join(' #')}` : ''}</div>
                </td>
                <td className="td">{t.service}</td>
                <td className="td"><ZdPriority t={t} /> <span className="text-[10px] text-slate-500">({`Sev-${t.severity}`})</span></td>
                <td className="td"><ZdStatus t={t} /></td>
                <td className="td">{t.assignedEngineerName || <span className="text-slate-500">in heap</span>}</td>
                <td className="td"><SlaTimer inc={t} /></td>
                {showScore && <td className="td font-mono text-xs">{Math.round(t.priorityScore)}</td>}
                <td className="td text-right whitespace-nowrap space-x-1">{actions?.(t)}</td>
              </tr>
            ))}
          </tbody>
        </table>
        {rows.length === 0 && <Empty>No tickets match.</Empty>}
      </div>
    </div>
  );
}
