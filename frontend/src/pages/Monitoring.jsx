import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Activity, Pause, Play, Send, Zap, Radar } from 'lucide-react';
import api, { errMsg } from '../api.js';
import { SevBadge, fmtTime, toast } from '../components/ui.jsx';
import { useTopic } from '../ws.js';

const SRC = { Splunk: 'text-orange-700', Prometheus: 'text-red-700', Grafana: 'text-amber-700', AppDynamics: 'text-sky-700' };

/** PUBLIC console (no login). Simulated Splunk / Prometheus / Grafana / AppDynamics alerts; shows only monitoring data. */
export default function Monitoring() {
  const [alerts, setAlerts] = useState([]);
  const [fresh, setFresh] = useState(null);
  const [cfg, setCfg] = useState({ streamEnabled: true, autoForward: false });

  useEffect(() => {
    api.get('/api/monitoring/alerts').then((r) => setAlerts(r.data)).catch(() => {});
    api.get('/api/monitoring/settings').then((r) => setCfg(r.data)).catch(() => {});
  }, []);

  useTopic('/topic/alerts', (a) => {
    setAlerts((l) => {
      const i = l.findIndex((x) => x.id === a.id);
      if (i >= 0) { const c = [...l]; c[i] = a; return c; }
      setFresh(a.id);
      return [a, ...l].slice(0, 60);
    });
  });

  const setting = async (patch) => {
    try { setCfg((await api.post('/api/monitoring/settings', patch)).data); } catch (e) { toast(errMsg(e), 'error'); }
  };
  const generate = () => api.post('/api/monitoring/generate').catch((e) => toast(errMsg(e), 'error'));
  const forward = async (a) => {
    try {
      const r = (await api.post(`/api/monitoring/alerts/${a.id}/forward`)).data;
      toast(`Incident ${r.incidentCode} created in SmartDesk`, 'ok');
    } catch (e) { toast(errMsg(e), 'error'); }
  };

  return (
    <div className="min-h-full">
      <header className="border-b border-slate-200 bg-slate-50">
        <div className="max-w-7xl mx-auto px-4 h-14 flex items-center gap-3">
          <Link to="/login" className="flex items-center gap-2 font-bold text-slate-900"><Radar className="text-indigo-600" size={20} /> SmartDesk <span className="text-indigo-600">Pro</span></Link>
          <span className="text-slate-400">/</span>
          <span className="text-sm flex items-center gap-1.5"><Activity size={15} className="text-emerald-600" /> Monitoring Console <span className="badge bg-emerald-500/20 text-emerald-700">public · no login</span></span>
          <Link to="/login" className="btn ml-auto">Sign in</Link>
        </div>
      </header>

      <main className="max-w-7xl mx-auto px-4 py-5 space-y-4">
        <div className="card flex flex-wrap items-center gap-3">
          <div className="flex items-center gap-2 text-sm">
            <span className={`w-2.5 h-2.5 rounded-full ${cfg.streamEnabled ? 'bg-emerald-400 animate-pulse' : 'bg-slate-300'}`} />
            {cfg.streamEnabled ? 'Live stream: a new alert every 5-10 s' : 'Stream paused'}
          </div>
          <button className="btn" onClick={() => setting({ streamEnabled: !cfg.streamEnabled })}>
            {cfg.streamEnabled ? <><Pause size={14} /> Pause</> : <><Play size={14} /> Resume</>}
          </button>
          <button className="btn" onClick={generate}><Zap size={14} /> Generate alert now</button>
          <label className="flex items-center gap-2 text-sm ml-auto cursor-pointer">
            <input type="checkbox" checked={cfg.autoForward} onChange={(e) => setting({ autoForward: e.target.checked })} />
            Auto-forward every alert to SmartDesk
          </label>
        </div>

        <div className="card p-0 overflow-x-auto">
          <table className="w-full">
            <thead>
              <tr>{['Alert ID', 'Source', 'Service', 'Severity', 'Description', 'Timestamp', ''].map((h) => <th key={h} className="th">{h}</th>)}</tr>
            </thead>
            <tbody>
              {alerts.map((a) => (
                <tr key={a.id} className={a.id === fresh ? 'flash' : ''}>
                  <td className="td font-mono text-xs">{a.alertId}</td>
                  <td className={`td font-semibold ${SRC[a.source] || ''}`}>{a.source}</td>
                  <td className="td">{a.service}</td>
                  <td className="td"><SevBadge s={a.severity} /></td>
                  <td className="td">{a.description}</td>
                  <td className="td font-mono text-xs text-slate-600">{fmtTime(a.timestamp)}</td>
                  <td className="td text-right whitespace-nowrap">
                    {a.forwarded
                      ? <span className="badge bg-emerald-500/20 text-emerald-700">→ {a.incidentCode}</span>
                      : <button className="btn btn-primary text-xs" onClick={() => forward(a)}><Send size={12} /> Forward to SmartDesk</button>}
                  </td>
                </tr>
              ))}
              {alerts.length === 0 && <tr><td className="td text-slate-500 text-center py-10" colSpan={7}>Waiting for the first alert…</td></tr>}
            </tbody>
          </table>
        </div>
      </main>
    </div>
  );
}
