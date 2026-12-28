import { useEffect, useMemo, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Bell, LogOut, X, Radar } from 'lucide-react';
import api from '../api.js';
import { useAuth } from '../auth.jsx';
import { useTopic } from '../ws.js';

// ---------------------------------------------------------------- toasts
const listeners = new Set();
export const toast = (message, kind = 'info') => listeners.forEach((l) => l({ id: Math.random(), message, kind }));

export function Toaster() {
  const [items, setItems] = useState([]);
  useEffect(() => {
    const l = (t) => {
      setItems((x) => [...x.slice(-3), t]);
      setTimeout(() => setItems((x) => x.filter((i) => i.id !== t.id)), 4500);
    };
    listeners.add(l);
    return () => listeners.delete(l);
  }, []);
  const color = { info: 'border-indigo-500', ok: 'border-emerald-500', error: 'border-red-500', warn: 'border-amber-500' };
  return (
    <div className="fixed top-4 right-4 z-50 space-y-2 w-80">
      {items.map((t) => (
        <div key={t.id} className={`slidein bg-white border-l-4 ${color[t.kind] || color.info} rounded-lg shadow-xl px-3 py-2 text-sm`}>
          {t.message}
        </div>
      ))}
    </div>
  );
}

// ---------------------------------------------------------------- meta (reference data, loaded once)
let metaCache = null;
export function useMeta() {
  const [meta, setMeta] = useState(metaCache);
  useEffect(() => {
    if (metaCache) return;
    api.get('/api/meta').then((r) => { metaCache = r.data; setMeta(r.data); }).catch(() => {});
  }, []);
  return meta;
}
export const refreshMeta = () => { metaCache = null; };

// ---------------------------------------------------------------- badges
export const SEV = {
  1: { label: 'Sev-1', cls: 'bg-red-500/20 text-red-700 ring-1 ring-red-500/40' },
  2: { label: 'Sev-2', cls: 'bg-orange-500/20 text-orange-700 ring-1 ring-orange-500/40' },
  3: { label: 'Sev-3', cls: 'bg-amber-500/20 text-amber-700 ring-1 ring-amber-500/40' },
  4: { label: 'Sev-4', cls: 'bg-sky-500/20 text-sky-700 ring-1 ring-sky-500/40' },
};
export const SEV_HEX = { 1: '#dc2626', 2: '#ea580c', 3: '#d97706', 4: '#0284c7' };

export const SevBadge = ({ s }) => <span className={`badge ${SEV[s]?.cls || ''}`}>{SEV[s]?.label || `Sev-${s}`}</span>;

const STATUS = {
  UNASSIGNED: 'bg-fuchsia-500/20 text-fuchsia-700',
  QUEUED: 'bg-indigo-500/20 text-indigo-700',
  IN_PROGRESS: 'bg-cyan-500/20 text-cyan-700',
  RESOLVED: 'bg-emerald-500/20 text-emerald-700',
  CLOSED: 'bg-slate-500/20 text-slate-700',
};
export const StatusBadge = ({ s }) => <span className={`badge ${STATUS[s] || ''}`}>{String(s).replace('_', ' ')}</span>;

const ZD = { New: 'bg-fuchsia-500/20 text-fuchsia-300', Open: 'bg-red-500/20 text-red-300', Pending: 'bg-sky-500/20 text-sky-300', 'On-hold': 'bg-slate-500/30 text-slate-200', Solved: 'bg-emerald-500/20 text-emerald-300', Closed: 'bg-slate-600/30 text-slate-300' };
/** Zendesk-style ticket status (New / Open / Pending / On-hold / Solved / Closed). Falls back to the internal status. */
export const ZdStatus = ({ t }) => (t.zdStatus ? <span className={`badge ${ZD[t.zdStatus] || ''}`}>{t.zdStatus}</span> : <StatusBadge s={t.status} />);
const ZP = { Urgent: 'text-red-300', High: 'text-orange-300', Normal: 'text-slate-300', Low: 'text-sky-300' };
export const ZdPriority = ({ t }) => (t.zdPriority ? <span className={`text-xs font-semibold ${ZP[t.zdPriority]}`}>{t.zdPriority}</span> : null);

export const Spinner = () => <div className="text-slate-500 text-sm p-6">Loading…</div>;

export const Empty = ({ children }) => <div className="text-slate-500 text-sm text-center py-8">{children}</div>;

export function Stat({ label, value, sub, tone = 'text-slate-900' }) {
  return (
    <div className="card">
      <div className="text-xs uppercase tracking-wide text-slate-500">{label}</div>
      <div className={`text-3xl font-bold mt-1 ${tone}`}>{value}</div>
      {sub && <div className="text-xs text-slate-500 mt-1">{sub}</div>}
    </div>
  );
}

export const fmtTime = (iso) => (iso ? new Date(iso).toLocaleTimeString() : '');
export const fmtDateTime = (iso) => (iso ? new Date(iso).toLocaleString() : '');

// ---------------------------------------------------------------- SLA countdown  Remaining = Target - Elapsed
export function useNow(ms = 1000) {
  const [n, setN] = useState(Date.now());
  useEffect(() => { const i = setInterval(() => setN(Date.now()), ms); return () => clearInterval(i); }, [ms]);
  return n;
}

export function SlaTimer({ inc }) {
  const now = useNow();
  // the server sends "minutes left" + clock speed (0 = paused); we count down locally between refreshes
  const seen = useMemo(() => Date.now(), [inc?.serverNow, inc?.status]);
  if (!inc) return null;
  if (inc.status === 'RESOLVED' || inc.status === 'CLOSED')
    return <span className={`text-xs ${inc.slaBreached ? 'text-red-600' : 'text-emerald-600'}`}>{inc.slaBreached ? 'SLA breached' : 'SLA met'}</span>;
  const scale = inc.slaScale ?? 1;
  const rem = (inc.slaRemainingMin ?? inc.slaTargetMin) - ((now - seen) / 60000) * scale;
  const tone = rem <= 0 ? 'text-red-600 font-bold' : rem < inc.slaTargetMin * 0.25 ? 'text-amber-600' : 'text-emerald-600';
  const txt = rem <= 0 ? `BREACHED ${Math.abs(Math.round(rem))}m` : `${rem < 10 ? rem.toFixed(1) : Math.round(rem)}m left`;
  return <span className={`font-mono text-xs ${tone}`}>{txt}{scale === 0 ? ' ⏸' : ''}</span>;
}

// ---------------------------------------------------------------- Modal
export function Modal({ title, onClose, children, wide }) {
  return (
    <div className="fixed inset-0 z-40 bg-slate-900/40 flex items-start justify-center overflow-y-auto p-4" onClick={onClose}>
      <div className={`card w-full ${wide ? 'max-w-5xl' : 'max-w-2xl'} mt-8`} onClick={(e) => e.stopPropagation()}>
        <div className="flex items-center justify-between mb-3">
          <h3 className="h2">{title}</h3>
          <button className="text-slate-600 hover:text-slate-900" onClick={onClose}><X size={18} /></button>
        </div>
        {children}
      </div>
    </div>
  );
}

export function Tabs({ tabs, value, onChange }) {
  return (
    <div className="flex flex-wrap gap-1 border-b border-slate-200 mb-4">
      {tabs.map((t) => (
        <button key={t.id} onClick={() => onChange(t.id)}
          className={`px-3 py-2 text-sm font-medium -mb-px border-b-2 transition ${value === t.id ? 'border-indigo-500 text-slate-900' : 'border-transparent text-slate-600 hover:text-slate-800'}`}>
          {t.label}
        </button>
      ))}
    </div>
  );
}

// ---------------------------------------------------------------- notification bell
function Bell_({ user }) {
  const [data, setData] = useState({ unread: 0, items: [] });
  const [open, setOpen] = useState(false);
  const load = () => api.get('/api/notifications').then((r) => setData(r.data)).catch(() => {});
  useEffect(() => { load(); }, []);
  useTopic(`/topic/notifications/${user.id}`, (n) => {
    toast(n.message, /BREACH|CRITICAL|ESCALAT|OVERLOAD/.test(n.type) ? 'warn' : 'info');
    load();
  });
  const toggle = () => {
    setOpen(!open);
    if (!open && data.unread) api.post('/api/notifications/read').then(() => setTimeout(load, 600));
  };
  return (
    <div className="relative">
      <button className="btn relative" onClick={toggle}>
        <Bell size={16} />
        {data.unread > 0 && <span className="absolute -top-1.5 -right-1.5 bg-red-500 text-white text-[10px] rounded-full px-1.5">{data.unread}</span>}
      </button>
      {open && (
        <div className="absolute right-0 mt-2 w-96 max-h-96 overflow-y-auto card z-30 shadow-2xl">
          <div className="text-xs uppercase text-slate-500 mb-2">Notifications</div>
          {data.items.length === 0 && <Empty>Nothing yet</Empty>}
          {data.items.map((n) => (
            <div key={n.id} className="border-b border-slate-200 py-2 text-sm">
              <div className="text-[10px] font-mono text-indigo-600">{n.type}</div>
              {n.message}
              <div className="text-[10px] text-slate-500">{fmtDateTime(n.createdAt)}</div>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}

// ---------------------------------------------------------------- page shell
// Left-panel colours. Change SIDEBAR_THEME to 'dark', 'blue' or 'green'.
const SIDEBAR_THEME = 'dark';
const SIDEBAR = {
  dark:  { aside: 'bg-slate-900 border-slate-800', on: 'bg-slate-700 text-white', off: 'text-slate-300 hover:bg-slate-800 hover:text-white', iconOn: 'text-white', iconOff: 'text-slate-400' },
  blue:  { aside: 'bg-sky-50 border-sky-100', on: 'bg-sky-600 text-white', off: 'text-slate-700 hover:bg-sky-100', iconOn: 'text-white', iconOff: 'text-sky-600' },
  green: { aside: 'bg-emerald-50 border-emerald-100', on: 'bg-emerald-600 text-white', off: 'text-slate-700 hover:bg-emerald-100', iconOn: 'text-white', iconOff: 'text-emerald-600' },
}[SIDEBAR_THEME];

export function Shell({ title, children, right, nav }) {
  const { user, logout } = useAuth();
  const nv = useNavigate();
  const items = nav?.items || [];
  return (
    <div className="min-h-full">
      <header className="sticky top-0 z-20 bg-white/90 backdrop-blur border-b border-slate-200">
        <div className={`${nav ? '' : 'max-w-7xl mx-auto'} px-4 h-14 flex items-center gap-3`}>
          <Link to="/" className="flex items-center gap-2 font-bold text-slate-900"><Radar className="text-indigo-600" size={20} /> SmartDesk <span className="text-indigo-600">Pro</span></Link>
          <span className="text-slate-400">/</span>
          <span className="text-slate-700 text-sm">{title}</span>
          <div className="ml-auto flex items-center gap-2">
            {right}
            <Link to="/monitoring" className="btn hidden sm:inline-flex">Monitoring</Link>
            {user && <Bell_ user={user} />}
            {user && <span className="text-xs text-slate-600 hidden md:block">{user.fullName} · {user.role}</span>}
            <button className="btn" onClick={() => { logout(); nv('/login'); }}><LogOut size={14} /> Logout</button>
          </div>
        </div>
      </header>
      {nav ? (
        <div className="flex">
          <aside className={`hidden md:flex flex-col gap-1 w-60 shrink-0 ${SIDEBAR.aside} border-r p-3 sticky top-14 h-[calc(100vh-3.5rem)] overflow-y-auto`}>
            {items.map((it) => {
              const Icon = it.icon;
              const on = nav.value === it.id;
              return (
                <button key={it.id} onClick={() => nav.onChange(it.id)}
                  className={`flex items-center gap-2.5 w-full text-left px-3 py-2 rounded-lg text-sm font-medium transition ${on ? SIDEBAR.on : SIDEBAR.off}`}>
                  {Icon && <Icon size={16} className={on ? SIDEBAR.iconOn : SIDEBAR.iconOff} />}
                  {it.label}
                </button>
              );
            })}
          </aside>
          <main className="flex-1 min-w-0 px-4 md:px-6 py-5">
            <div className="md:hidden flex gap-1 overflow-x-auto pb-2 mb-3 border-b border-slate-200">
              {items.map((it) => (
                <button key={it.id} onClick={() => nav.onChange(it.id)}
                  className={`whitespace-nowrap px-3 py-1.5 rounded-lg text-sm font-medium ${nav.value === it.id ? 'bg-indigo-50 text-indigo-700' : 'text-slate-600'}`}>{it.label}</button>
              ))}
            </div>
            {children}
          </main>
        </div>
      ) : (
        <main className="max-w-7xl mx-auto px-4 py-5">{children}</main>
      )}
    </div>
  );
}
