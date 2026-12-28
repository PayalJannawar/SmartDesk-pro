import { useEffect, useMemo, useState } from 'react';
import { Network, Search } from 'lucide-react';
import api, { errMsg } from '../api.js';
import { SevBadge, StatusBadge, Tabs, Empty, fmtTime, toast } from '../components/ui.jsx';
import { useLive, useTopic } from '../ws.js';

/* ============================================================================================
   Algorithm Visualization - LIVE DATA ONLY.
   Every panel reads the real heap, engineer queues, service graph, knowledge base and incident
   table through the REST API and refreshes on every WebSocket event (/topic/incidents, /topic/tick,
   /topic/algo). There are no sample values: create a ticket anywhere and it shows up here.
   ============================================================================================ */

const OPEN = ['UNASSIGNED', 'QUEUED', 'IN_PROGRESS'];
const VIZ_SEV = { 1: '#dc2626', 2: '#ea580c', 3: '#d97706', 4: '#0284c7' };

const Note = ({ children }) => <div className="text-sm text-slate-600 border-l-2 border-indigo-500 pl-3">{children}</div>;
const Mono = ({ children, className = '' }) => <span className={`font-mono ${className}`}>{children}</span>;

// ---------------------------------------------------------------------------- heap tree (also used by the Admin "Global priority heap" tab)
export function HeapTree({ items, width = 780 }) {
  const shown = items.slice(0, 31);
  if (shown.length === 0) return <Empty>Heap is empty - every ticket has already been assigned to an engineer.</Empty>;
  const levels = Math.floor(Math.log2(shown.length)) + 1;
  const H = levels * 76 + 20;
  const pos = (i) => {
    const l = Math.floor(Math.log2(i + 1));
    return { x: ((i - (2 ** l - 1) + 0.5) / 2 ** l) * width, y: l * 76 + 34 };
  };
  return (
    <svg viewBox={`0 0 ${width} ${H}`} className="w-full" style={{ maxHeight: 460 }}>
      {shown.map((_, i) => {
        if (i === 0) return null;
        const a = pos(Math.floor((i - 1) / 2)), b = pos(i);
        return <line key={`e${i}`} x1={a.x} y1={a.y} x2={b.x} y2={b.y} stroke="#cbd5e1" strokeWidth="1.5" />;
      })}
      {shown.map((it, i) => {
        const p = pos(i);
        const fill = VIZ_SEV[it.severity] || '#4f46e5';
        return (
          <g key={it.id ?? i}>
            <circle cx={p.x} cy={p.y} r={i === 0 ? 26 : 22} fill={fill} stroke={i === 0 ? '#312e81' : '#fff'} strokeWidth={i === 0 ? 3 : 2} />
            <text x={p.x} y={p.y - 2} textAnchor="middle" fontSize="10" fontWeight="700" fill="#fff">{it.code || it.label}</text>
            <text x={p.x} y={p.y + 10} textAnchor="middle" fontSize="9" fill="#fff">{Math.round(it.score)}</text>
            <text x={p.x} y={p.y + 38} textAnchor="middle" fontSize="8" fill="#64748b">[{i}]</text>
          </g>
        );
      })}
    </svg>
  );
}

// ---------------------------------------------------------------------------- live ticket strip
function LiveTickets({ tickets, selId, onSelect }) {
  const open = tickets.filter((t) => OPEN.includes(t.status));
  return (
    <div className="card">
      <div className="flex items-center justify-between mb-2">
        <div className="h2">Live tickets <span className="text-sm font-normal text-slate-500">{open.length} open</span></div>
        <div className="text-xs text-slate-500">Click a ticket to follow it in the Greedy, Graph and LCS tabs</div>
      </div>
      {open.length === 0 ? <Empty>No open tickets. Create one from the Customer, Agent or Monitoring screen and it appears here instantly.</Empty> : (
        <div className="overflow-x-auto">
          <table className="w-full">
            <thead><tr>{['Ticket', 'Title', 'Sev', 'Status', 'Team', 'Engineer', 'Score'].map((h) => <th key={h} className="th">{h}</th>)}</tr></thead>
            <tbody>
              {open.slice(0, 8).map((t) => (
                <tr key={t.id} onClick={() => onSelect(t.id)} className={`cursor-pointer hover:bg-slate-50 ${t.id === selId ? 'bg-indigo-50' : ''}`}>
                  <td className="td font-mono text-indigo-700">{t.code}</td>
                  <td className="td max-w-xs truncate">{t.title}</td>
                  <td className="td"><SevBadge s={t.severity} /></td>
                  <td className="td"><StatusBadge s={t.status} /></td>
                  <td className="td text-xs">{t.team}</td>
                  <td className="td">{t.assignedEngineerName || <span className="text-slate-400">waiting in heap</span>}</td>
                  <td className="td font-mono">{Math.round(t.priorityScore)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}

// ---------------------------------------------------------------------------- shared live log hook
function useAlgoLogs(filter) {
  const [logs, setLogs] = useState([]);
  useEffect(() => { api.get('/api/algo/logs').then((r) => setLogs(r.data)).catch(() => {}); }, []);
  useTopic('/topic/algo', (l) => setLogs((x) => (x.some((y) => y.id === l.id) ? x : [l, ...x].slice(0, 100))));
  return filter ? logs.filter(filter) : logs;
}

const LOG_COLOR = { HEAP: 'text-fuchsia-700', GREEDY: 'text-emerald-700', PRIORITY_QUEUE: 'text-indigo-700', ESCALATION: 'text-red-700', WORKFLOW: 'text-cyan-700' };

function LogLines({ rows, empty }) {
  if (rows.length === 0) return <Empty>{empty}</Empty>;
  return (
    <div className="font-mono text-xs space-y-1">
      {rows.map((l) => (
        <div key={l.id} className="border-b border-slate-100 pb-1">
          <span className="text-slate-400">{fmtTime(l.createdAt)}</span> <span className={`font-bold ${LOG_COLOR[l.algorithm] || 'text-slate-700'}`}>{l.algorithm}</span> {l.action}
          <div className="text-slate-500 break-words">{l.detail}</div>
        </div>
      ))}
    </div>
  );
}

// ---------------------------------------------------------------------------- 1. HEAP
function HeapPanel() {
  const [h, setH] = useState({ size: 0, items: [] });
  useLive(['/topic/incidents', '/topic/tick'], () => api.get('/api/algo/heap').then((r) => setH(r.data)).catch(() => {}));
  const ops = useAlgoLogs((l) => l.algorithm === 'HEAP').slice(0, 8);
  return (
    <div className="space-y-4">
      <Note>Unassigned tickets wait in one max-heap ordered by priority score. The root is the next ticket to be assigned.</Note>
      <div className="card">
        <div className="flex justify-between mb-2">
          <div className="h2">Global heap <span className="text-sm font-normal text-slate-500">size {h.size}</span></div>
          <div className="text-xs text-slate-500">last operation: {h.lastComparisons} comparisons, {h.lastSwaps} swaps</div>
        </div>
        <HeapTree items={h.items} />
        {h.items.length > 0 && (
          <div className="flex flex-wrap gap-1 mt-3">
            {h.items.map((it) => <span key={it.id} className="badge bg-slate-100 text-slate-700 font-mono">[{it.index}] {it.code} · {Math.round(it.score)}</span>)}
          </div>
        )}
      </div>
      <div className="card">
        <div className="h2 mb-2">Recent heap operations</div>
        <LogLines rows={ops} empty="No heap operations yet." />
      </div>
    </div>
  );
}

// ---------------------------------------------------------------------------- 2. GREEDY
const COLS = [['skill', 'Skill'], ['workload', 'Workload'], ['capacity', 'Capacity'], ['availability', 'Availability'], ['experience', 'Experience'], ['seniorBonus', 'Senior bonus']];

function ScoreTable({ d }) {
  if (!d) return null;
  const w = d.chosen;
  return (
    <div className="overflow-x-auto">
      <table className="w-full">
        <thead><tr><th className="th">Engineer</th>{COLS.map(([k, l]) => <th key={k} className="th">{l}</th>)}<th className="th">Total</th></tr></thead>
        <tbody>
          {d.table.map((c) => {
            const win = w && c.id === w.id;
            return (
              <tr key={c.id} className={win ? 'bg-emerald-50' : !c.eligible ? 'opacity-50' : ''}>
                <td className="td font-semibold">{c.name} {win && <span className="badge bg-emerald-100 text-emerald-700">BEST</span>}{!c.eligible && <span className="badge bg-slate-100 text-slate-600 ml-1">{c.reason}</span>}</td>
                {COLS.map(([k]) => <td key={k} className="td font-mono text-xs">{c[k]}</td>)}
                <td className="td font-mono font-bold">{c.eligible ? c.total : '—'}</td>
              </tr>
            );
          })}
        </tbody>
      </table>
      {!w && <div className="text-amber-700 text-sm mt-2">No eligible engineer - this ticket would wait in the global heap.</div>}
    </div>
  );
}

function GreedyPanel({ ticket }) {
  const [d, setD] = useState(null);
  const key = ticket ? `${ticket.team}|${ticket.severity}|${ticket.escalationLevel}` : '';
  useLive(['/topic/incidents'], () => {
    if (!ticket) { setD(null); return; }
    api.get('/api/algo/greedy', { params: { team: ticket.team, severity: ticket.severity, escalation: ticket.escalationLevel } }).then((r) => setD(r.data)).catch(() => {});
  }, [key]);
  const logs = useAlgoLogs((l) => l.algorithm === 'GREEDY').slice(0, 8);
  return (
    <div className="space-y-4">
      <Note>For each ticket taken from the heap, the engineer with the highest total score is chosen. The table scores the live engineers against the selected ticket using their current load.</Note>
      <div className="card">
        {ticket ? (
          <>
            <div className="h2 mb-2">Scores for <Mono className="text-indigo-700">{ticket.code}</Mono> <span className="text-sm font-normal text-slate-500">team {ticket.team} · Sev-{ticket.severity} · escalation {ticket.escalationLevel}</span></div>
            <ScoreTable d={d} />
          </>
        ) : <Empty>No ticket selected.</Empty>}
      </div>
      <div className="card">
        <div className="h2 mb-2">Real assignments</div>
        <LogLines rows={logs} empty="No assignments yet." />
      </div>
    </div>
  );
}

// ---------------------------------------------------------------------------- 3. PRIORITY QUEUES
function QueuesPanel() {
  const [w, setW] = useState([]);
  useLive(['/topic/incidents', '/topic/tick'], () => api.get('/api/algo/queues').then((r) => setW(r.data)).catch(() => {}));
  return (
    <div className="space-y-4">
      <Note>Every engineer owns one priority queue. When the current ticket is resolved, the highest-scoring queued ticket moves to In Progress.</Note>
      {w.length === 0 ? <Empty>No engineers found.</Empty> : (
        <div className="grid md:grid-cols-2 xl:grid-cols-3 gap-3">
          {w.map((e) => (
            <div key={e.id} className="card">
              <div className="flex justify-between"><b>{e.name}</b><span className="text-xs text-slate-500">{e.load}/{e.capacity}{e.senior ? ' · senior' : ''}{!e.available ? ' · away' : ''}</span></div>
              <div className="text-[11px] text-slate-500 mb-2">{e.skills.join(', ')}</div>
              <div className="text-xs font-semibold text-cyan-700">In progress</div>
              {e.inProgress ? <div className="text-sm font-mono flex items-center gap-2">{e.inProgress.code} <SevBadge s={e.inProgress.severity} /></div> : <div className="text-sm text-slate-400">—</div>}
              <div className="text-xs font-semibold text-indigo-700 mt-2">Queue (highest score first)</div>
              {e.queue.length === 0 && <div className="text-sm text-slate-400">—</div>}
              {e.queue.map((q, i) => (
                <div key={q.id} className="flex items-center justify-between text-sm font-mono py-0.5">
                  <span><span className="text-slate-400">{i}</span> {q.code}</span>
                  <span className="flex gap-2 items-center"><SevBadge s={q.severity} /><span className="text-xs text-slate-600">{Math.round(q.score)}</span></span>
                </div>
              ))}
            </div>
          ))}
        </div>
      )}
    </div>
  );
}

// ---------------------------------------------------------------------------- 4. GRAPH
function GraphPanel({ ticket, tickets }) {
  const [g, setG] = useState(null);
  const [pick, setPick] = useState(null);
  const [info, setInfo] = useState(null);
  useEffect(() => { setPick(null); }, [ticket?.id]);
  useEffect(() => { api.get('/api/algo/graph').then((r) => setG(r.data)).catch(() => {}); }, []);
  const svc = pick || (ticket && g?.nodes.some((n) => n.name === ticket.service) ? ticket.service : g?.nodes[0]?.name);
  useLive(['/topic/incidents'], () => { if (svc) api.get('/api/algo/graph/impact', { params: { service: svc } }).then((r) => setInfo(r.data)).catch(() => {}); }, [svc]);

  const openBy = useMemo(() => {
    const m = {};
    tickets.filter((t) => OPEN.includes(t.status)).forEach((t) => { m[t.service] = (m[t.service] || 0) + 1; });
    return m;
  }, [tickets]);

  const layout = useMemo(() => {
    if (!g || g.nodes.length === 0) return null;
    const parents = {};
    g.nodes.forEach((n) => { parents[n.name] = []; });
    g.edges.forEach((e) => parents[e.to].push(e.from));
    const memo = {}, stack = new Set();
    const depth = (n) => {
      if (memo[n] !== undefined) return memo[n];
      if (stack.has(n)) return 0;
      stack.add(n);
      const v = parents[n].length ? 1 + Math.max(...parents[n].map(depth)) : 0;
      stack.delete(n);
      memo[n] = v;
      return v;
    };
    const layers = {};
    g.nodes.forEach((n) => { (layers[depth(n.name)] ||= []).push(n.name); });
    const L = Object.keys(layers).length, W = 920, maxRows = Math.max(...Object.values(layers).map((x) => x.length));
    const H = Math.max(260, maxRows * 70 + 40);
    const p = {};
    Object.entries(layers).forEach(([l, names]) => names.forEach((nm, i) => { p[nm] = { x: 90 + Number(l) * ((W - 180) / Math.max(1, L - 1)), y: ((i + 1) * H) / (names.length + 1) }; }));
    return { p, W, H };
  }, [g]);

  const hit = new Set(info?.impact?.order || []);
  const treeEdges = new Set((info?.impact?.treeEdges || []).map((e) => `${e[0]}>${e[1]}`));
  const roots = new Set(info?.rootCauses?.order || []);

  return (
    <div className="space-y-4">
      <Note>When a service fails, a BFS lists every service that depends on it. That count (×25) is part of the ticket's priority score. Services with open tickets are outlined in amber.</Note>
      <div className="card">
        {g && layout ? (
          <>
            <div className="flex gap-3 items-end mb-2">
              <div><label className="label">Failing service (or click a node)</label>
                <select className="input" value={svc || ''} onChange={(e) => setPick(e.target.value)}>{g.nodes.map((n) => <option key={n.name}>{n.name}</option>)}</select></div>
              {info?.known && <div className="text-sm text-slate-700 pb-2">Impacts <b className="text-red-600">{info.impact.order.length - 1}</b> downstream service(s).</div>}
            </div>
            <svg viewBox={`0 0 ${layout.W} ${layout.H}`} className="w-full">
              <defs>
                <marker id="arr" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="6" markerHeight="6" orient="auto"><path d="M0,0 L10,5 L0,10 z" fill="#94a3b8" /></marker>
                <marker id="arrhot" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="6" markerHeight="6" orient="auto"><path d="M0,0 L10,5 L0,10 z" fill="#dc2626" /></marker>
              </defs>
              {g.edges.map((e, i) => {
                const a = layout.p[e.from], b = layout.p[e.to], hot = treeEdges.has(`${e.from}>${e.to}`);
                return <line key={i} x1={a.x + 48} y1={a.y} x2={b.x - 50} y2={b.y} stroke={hot ? '#dc2626' : '#cbd5e1'} strokeWidth={hot ? 3 : 1.5} markerEnd={`url(#${hot ? 'arrhot' : 'arr'})`} />;
              })}
              {g.nodes.map((n) => {
                const p = layout.p[n.name], isRoot = n.name === svc, isHit = hit.has(n.name), isCause = roots.has(n.name) && !isRoot;
                const fill = isRoot ? '#dc2626' : isHit ? '#f97316' : isCause ? '#0ea5e9' : '#f1f5f9';
                const dark = isRoot || isHit || isCause;
                const open = openBy[n.name];
                return (
                  <g key={n.name} onClick={() => setPick(n.name)} style={{ cursor: 'pointer' }}>
                    <rect x={p.x - 48} y={p.y - 18} width="96" height="36" rx="8" fill={fill} stroke={open ? '#d97706' : '#94a3b8'} strokeWidth={open ? 3 : 1} />
                    <text x={p.x} y={p.y + 4} textAnchor="middle" fontSize="11" fontWeight="600" fill={dark ? '#fff' : '#0f172a'}>{n.name}</text>
                    {open && <text x={p.x + 44} y={p.y - 22} textAnchor="end" fontSize="10" fontWeight="700" fill="#b45309">{open} open</text>}
                    {isHit && !isRoot && info?.impact && <text x={p.x - 44} y={p.y - 22} fontSize="10" fill="#c2410c">L{info.impact.level[n.name]}</text>}
                  </g>
                );
              })}
            </svg>
            <div className="flex gap-4 text-xs text-slate-600 mt-1">
              <span><span className="inline-block w-3 h-3 bg-red-600 rounded mr-1" />failed</span>
              <span><span className="inline-block w-3 h-3 bg-orange-500 rounded mr-1" />impacted (BFS level)</span>
              <span><span className="inline-block w-3 h-3 bg-sky-500 rounded mr-1" />root-cause candidate</span>
            </div>
            {info?.known && (
              <div className="grid md:grid-cols-2 gap-4 mt-3 text-sm">
                <div><div className="text-xs uppercase text-slate-500">BFS visit order</div><Mono>{info.impact.order.join(' → ')}</Mono></div>
                <div><div className="text-xs uppercase text-slate-500">Root-cause candidates</div><Mono>{info.rootCauses.order.slice(1).join(', ') || 'none (source service)'}</Mono></div>
              </div>
            )}
          </>
        ) : <Empty>Loading the service graph…</Empty>}
      </div>
    </div>
  );
}

// ---------------------------------------------------------------------------- 5. TRIE
function TriePanel() {
  const [q, setQ] = useState('');
  const [d, setD] = useState(null);
  useLive(['/topic/incidents'], () => api.get('/api/algo/trie', { params: { q } }).then((r) => setD(r.data)).catch(() => {}), [q]);
  const last = d?.trace?.[d.trace.length - 1];
  return (
    <div className="space-y-4">
      <Note>Knowledge-base titles are stored word by word in a trie. Typing a prefix walks one path and returns the matching articles without scanning the table.</Note>
      <div className="card">
        <div className="relative"><Search size={14} className="absolute left-3 top-3 text-slate-400" /><input className="input pl-8" value={q} onChange={(e) => setQ(e.target.value)} placeholder="Type a prefix of a knowledge-base word…" /></div>
        {d && (
          <div className="grid md:grid-cols-2 gap-5 mt-4">
            <div>
              <div className="text-xs uppercase text-slate-500 mb-1">Trie walk</div>
              {d.trace.length === 0 ? <div className="text-sm text-slate-400">Type something to see the path.</div> : (
                <>
                  <div className="flex flex-wrap items-center gap-1 font-mono text-sm">
                    <span className="badge bg-slate-100 text-slate-700">root</span>
                    {d.trace.filter((s) => s.prefix !== '(root)').map((s) => (
                      <span key={s.prefix} className="flex items-center gap-1">→ <span className="badge bg-indigo-100 text-indigo-700">{s.prefix[s.prefix.length - 1]}<span className="ml-1 text-[10px] text-slate-500">{s.matches}</span></span></span>
                    ))}
                  </div>
                  {last && <div className="text-xs text-slate-500 mt-2">Next letters: {last.children.join(', ') || 'end of word'}</div>}
                </>
              )}
            </div>
            <div>
              <div className="text-xs uppercase text-slate-500 mb-1">{d.results.length} article(s)</div>
              {d.results.slice(0, 8).map((a) => <div key={a.id} className="text-sm py-1 border-b border-slate-100">{a.title}</div>)}
              {d.results.length === 0 && <div className="text-sm text-slate-400">No articles.</div>}
            </div>
          </div>
        )}
      </div>
    </div>
  );
}

// ---------------------------------------------------------------------------- 6. LCS
function LcsPanel({ ticket }) {
  const [sim, setSim] = useState([]);
  const [d, setD] = useState(null);
  useLive(['/topic/incidents'], async () => {
    if (!ticket) { setSim([]); setD(null); return; }
    try {
      const s = (await api.get('/api/algo/lcs/similar', { params: { incidentId: ticket.id } })).data;
      setSim(s);
      if (s[0]) setD((await api.get('/api/algo/lcs/compare', { params: { a: ticket.title, b: s[0].title } })).data);
      else setD(null);
    } catch { /* keep last */ }
  }, [ticket?.id]);

  const path = useMemo(() => {
    const s = new Set();
    if (!d) return s;
    let i = d.a.length, j = d.b.length;
    while (i > 0 && j > 0) {
      if (d.a[i - 1] === d.b[j - 1]) { s.add(`${i}-${j}`); i--; j--; } else if (d.table[i - 1][j] >= d.table[i][j - 1]) i--; else j--;
    }
    return s;
  }, [d]);

  if (!ticket) return <Empty>No ticket selected.</Empty>;
  return (
    <div className="space-y-4">
      <Note>The Longest Common Subsequence of two texts measures how alike they are. The selected ticket is compared with every earlier incident.</Note>
      <div className="card">
        <div className="h2 mb-2">Incidents similar to <Mono className="text-indigo-700">{ticket.code}</Mono></div>
        {sim.map((s) => (
          <div key={s.id} className="flex justify-between border-b border-slate-100 py-1.5 text-sm">
            <span><span className="font-mono text-indigo-700">{s.code}</span> {s.title} <span className="text-xs text-slate-500">common: {s.commonWords.join(', ') || '—'}</span></span>
            <span className="badge bg-emerald-100 text-emerald-700">{s.score}% match</span>
          </div>
        ))}
        {sim.length === 0 && <Empty>No similar incidents above 30%.</Empty>}
      </div>
      {d && d.a.length > 0 && d.b.length > 0 && (
        <div className="card overflow-x-auto">
          <div className="h2 mb-2">DP table: this ticket vs best match <Mono className="text-indigo-700">{sim[0].code}</Mono></div>
          <table className="text-xs font-mono border-collapse">
            <thead><tr><th className="p-1" /><th className="p-1" />{d.b.map((w, j) => <th key={j} className="p-1 text-indigo-700">{w}</th>)}</tr></thead>
            <tbody>
              <tr><td /><td className="p-1 text-center text-slate-400">0</td>{d.b.map((_, j) => <td key={j} className="p-1 text-center text-slate-400">0</td>)}</tr>
              {d.a.map((w, i) => (
                <tr key={i}>
                  <td className="p-1 text-indigo-700 pr-2">{w}</td><td className="p-1 text-center text-slate-400">0</td>
                  {d.b.map((_, j) => <td key={j} className={`p-1 text-center border border-slate-200 ${path.has(`${i + 1}-${j + 1}`) ? 'bg-emerald-100 text-emerald-800 font-bold' : ''}`}>{d.table[i + 1][j + 1]}</td>)}
                </tr>
              ))}
            </tbody>
          </table>
          <div className="text-sm mt-2">Common words: <b className="text-emerald-700">{d.lcs.join(' ') || '∅'}</b> · length {d.lcsLength} · similarity {d.similarityPct}%</div>
        </div>
      )}
    </div>
  );
}

// ---------------------------------------------------------------------------- 7. DYNAMIC PROGRAMMING (also used by the Engineer portal)
export function DpResult({ r, capacity }) {
  const cnt = (v) => Math.floor(v / 1_000_000);
  return (
    <div className="space-y-3">
      <div className="grid sm:grid-cols-3 gap-3">
        <div className="card"><div className="text-xs text-slate-500">DP selection</div><div className="text-2xl font-bold text-emerald-600">{r.dpCount} tickets</div><div className="text-xs text-slate-500">{r.usedMinutes} of {capacity} min used</div></div>
        <div className="card"><div className="text-xs text-slate-500">Queue order (greedy FIFO)</div><div className="text-2xl font-bold text-amber-600">{r.fifoCount} tickets</div></div>
        <div className="card"><div className="text-xs text-slate-500">Gain</div><div className="text-2xl font-bold text-slate-900">{r.dpCount - r.fifoCount >= 0 ? '+' : ''}{r.dpCount - r.fifoCount}</div></div>
      </div>
      <div className="flex flex-wrap gap-2">
        {r.tasks.map((t) => {
          const on = r.chosen.some((c) => c.id === t.id);
          return <span key={t.id} className={`badge ${on ? 'bg-emerald-100 text-emerald-800 ring-1 ring-emerald-500' : 'bg-slate-100 text-slate-500 line-through'}`}>{t.label} · {t.minutes}m</span>;
        })}
      </div>
      {r.table && (
        <div className="overflow-x-auto">
          <div className="text-xs text-slate-500 mb-1">dp[i][w] = most tickets finishable using the first i tickets in w×{r.unit} minutes</div>
          <table className="text-xs font-mono border-collapse">
            <thead><tr><th className="p-1 text-slate-500">i \ w</th>{Array.from({ length: r.capUnits + 1 }, (_, w) => <th key={w} className="p-1 text-slate-500">{w * r.unit}</th>)}</tr></thead>
            <tbody>
              {r.table.map((row, i) => (
                <tr key={i}>
                  <td className="p-1 text-indigo-700 pr-2 whitespace-nowrap">{i === 0 ? '∅' : r.tasks[i - 1].label.slice(0, 12)}</td>
                  {row.map((v, w) => <td key={w} className={`p-1 text-center border border-slate-200 ${i === r.tasks.length && w === r.capUnits ? 'bg-emerald-100 text-emerald-800 font-bold' : ''}`}>{cnt(v)}</td>)}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}

function DpPanel() {
  const [engs, setEngs] = useState([]);
  const [engId, setEngId] = useState('');
  const [r, setR] = useState(null);
  const [mins, setMins] = useState(null);
  const id = engId || engs[0]?.id || '';
  useLive(['/topic/incidents', '/topic/tick'], async () => {
    try {
      const list = (await api.get('/api/algo/queues')).data;
      setEngs(list);
      const pick = engId || list[0]?.id;
      if (!pick) return;
      setMins(list.find((e) => String(e.id) === String(pick))?.shiftMinutesLeft ?? null);
      setR((await api.get('/api/algo/dp', { params: { engineerId: pick } })).data);
    } catch { /* keep last */ }
  }, [engId]);
  return (
    <div className="space-y-4">
      <Note>An engineer's queued tickets have estimated durations and the shift has limited minutes left. A 0/1 knapsack DP picks the subset that finishes the most tickets.</Note>
      <div className="card">
        <div className="flex items-end gap-3 mb-3">
          <div><label className="label">Engineer</label>
            <select className="input" value={id} onChange={(e) => setEngId(e.target.value)}>{engs.map((e) => <option key={e.id} value={e.id}>{e.name}</option>)}</select></div>
          {mins !== null && <div className="text-sm text-slate-600 pb-2">{mins} min left in shift</div>}
        </div>
        {r && r.tasks.length > 0 ? <DpResult r={r} capacity={mins ?? r.usedMinutes} /> : <Empty>This engineer has no queued tickets.</Empty>}
      </div>
    </div>
  );
}

// ---------------------------------------------------------------------------- SLA
// ---------------------------------------------------------------------------- ROUTING COMPARISON (simulator)
function RoutingPanel() {
  const [f, setF] = useState({ tickets: 120, duration: 480, runs: 20, seed: 7 });
  const [r, setR] = useState(null);
  const [busy, setBusy] = useState(false);
  const run = async () => {
    setBusy(true);
    try { setR((await api.get('/api/algo/compare', { params: f })).data); } catch (e) { toast(errMsg(e), 'error'); }
    setBusy(false);
  };
  useEffect(() => { run(); /* eslint-disable-next-line */ }, []);
  const up = (k) => (e) => setF({ ...f, [k]: Number(e.target.value) });
  const cols = [['avgWait', 'Avg wait (min)'], ['p90Wait', 'P90 wait'], ['sev12AvgWait', 'Sev-1/2 wait'], ['slaBreachPct', 'SLA breached %'], ['sev12BreachPct', 'Sev-1/2 breached %'], ['skillMismatchPct', 'Skill mismatch %'], ['loadStdDev', 'Load spread'], ['avgResolution', 'Avg resolution']];
  const best = (k) => (r ? Math.min(...r.rows.map((x) => x[k])) : 0);
  return (
    <div className="space-y-4">
      <div className="card">
        <div className="grid grid-cols-2 md:grid-cols-5 gap-3 items-end">
          <div><label className="label">Tickets</label><input className="input" type="number" value={f.tickets} onChange={up('tickets')} /></div>
          <div><label className="label">Period (min)</label><input className="input" type="number" value={f.duration} onChange={up('duration')} /></div>
          <div><label className="label">Runs averaged</label><input className="input" type="number" value={f.runs} onChange={up('runs')} /></div>
          <div><label className="label">Seed</label><input className="input" type="number" value={f.seed} onChange={up('seed')} /></div>
          <button className="btn btn-primary" onClick={run} disabled={busy}>{busy ? 'Simulating…' : 'Run simulation'}</button>
        </div>
      </div>
      {r && (
        <>
          <div className="card p-0 overflow-x-auto">
            <table className="w-full">
              <thead><tr><th className="th">Configuration</th>{cols.map(([k, l]) => <th className="th" key={k}>{l}</th>)}</tr></thead>
              <tbody>
                {r.rows.map((m) => (
                  <tr key={m.label}>
                    <td className="td font-semibold">{m.label}</td>
                    {cols.map(([k]) => <td key={k} className={`td font-mono text-xs ${m[k] === best(k) ? 'text-emerald-300 font-bold bg-emerald-500/10' : ''}`}>{m[k]}</td>)}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <div className="text-xs text-slate-500">Lower is better. Green = best in the column.</div>
          <details className="card text-sm">
            <summary className="cursor-pointer font-semibold">Assumptions</summary>
            <ul className="list-disc ml-5 mt-2 space-y-0.5">{r.assumptions.map((a) => <li key={a}>{a}</li>)}</ul>
          </details>
        </>
      )}
    </div>
  );
}

function SlaPanel() {
  const [rows, setRows] = useState([]);
  useLive(['/topic/incidents', '/topic/tick'], () => api.get('/api/algo/sla').then((r) => setRows(r.data)).catch(() => {}));
  const tone = { OK: 'text-emerald-600', WARNING: 'text-amber-600', BREACHED: 'text-red-600' };
  return (
    <div className="space-y-4">
      <Note>Remaining = Target − Elapsed. When it reaches zero the escalation engine raises the ticket's priority and moves it to a senior engineer.</Note>
      <div className="card p-0 overflow-x-auto">
        <table className="w-full">
          <thead><tr>{['Ticket', 'Sev', 'Target (min)', 'Elapsed (min)', 'Remaining (min)', 'State', 'Score'].map((h) => <th className="th" key={h}>{h}</th>)}</tr></thead>
          <tbody>{rows.map((r) => (
            <tr key={r.code}><td className="td font-mono text-indigo-700">{r.code}</td><td className="td"><SevBadge s={r.severity} /></td><td className="td">{r.target}</td><td className="td">{r.elapsed}</td>
              <td className={`td font-mono ${tone[r.state]}`}>{r.remaining}</td><td className={`td font-semibold ${tone[r.state]}`}>{r.state}</td><td className="td font-mono">{r.score}</td></tr>))}</tbody>
        </table>
        {rows.length === 0 && <Empty>No open tickets.</Empty>}
      </div>
    </div>
  );
}

// ---------------------------------------------------------------------------- live log
export function AlgoLog({ limit = 40 }) {
  const logs = useAlgoLogs();
  return (
    <div className="card">
      <div className="h2 mb-2">Live algorithm log</div>
      <div className="max-h-96 overflow-y-auto"><LogLines rows={logs.slice(0, limit)} empty="Nothing has happened yet." /></div>
    </div>
  );
}

const TABS = [
  { id: 'heap', label: '1 · Heap' }, { id: 'greedy', label: '2 · Greedy' }, { id: 'queues', label: '3 · Priority queues' },
  { id: 'graph', label: '4 · Graph' }, { id: 'trie', label: '5 · Trie' }, { id: 'lcs', label: '6 · LCS' }, { id: 'dp', label: '7 · Dynamic programming' },
  { id: 'routing', label: '★ Routing comparison' }, { id: 'sla', label: 'SLA' }, { id: 'log', label: 'Live log' },
];

export default function AlgoViz() {
  const [tab, setTab] = useState('heap');
  const [tickets, setTickets] = useState([]);
  const [selId, setSelId] = useState(null);
  useLive(['/topic/incidents', '/topic/tick'], () => api.get('/api/incidents').then((r) => setTickets([...r.data].sort((a, b) => b.id - a.id))).catch(() => {}));
  const open = tickets.filter((t) => OPEN.includes(t.status));
  const ticket = open.find((t) => t.id === selId) || open[0] || null;

  return (
    <div className="space-y-4">
      <div className="flex items-center gap-2 text-slate-600 text-sm"><Network size={16} className="text-indigo-600" /> Live view of the real heap, queues, graph and knowledge base - updates the moment a ticket changes.</div>
      <LiveTickets tickets={tickets} selId={ticket?.id} onSelect={setSelId} />
      <Tabs tabs={TABS} value={tab} onChange={setTab} />
      {tab === 'heap' && <HeapPanel />}
      {tab === 'greedy' && <GreedyPanel ticket={ticket} />}
      {tab === 'queues' && <QueuesPanel />}
      {tab === 'graph' && <GraphPanel ticket={ticket} tickets={tickets} />}
      {tab === 'trie' && <TriePanel />}
      {tab === 'lcs' && <LcsPanel ticket={ticket} />}
      {tab === 'dp' && <DpPanel />}
      {tab === 'routing' && <RoutingPanel />}
      {tab === 'sla' && <SlaPanel />}
      {tab === 'log' && <AlgoLog limit={100} />}
    </div>
  );
}
