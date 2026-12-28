import { useState } from 'react';
import { useForm } from 'react-hook-form';
import { Link, useNavigate } from 'react-router-dom';
import { Activity, Radar } from 'lucide-react';
import { HOME, useAuth } from '../auth.jsx';
import { errMsg } from '../api.js';

// quick sign-in: [role tab, [name, detail, username, password]...]
const ROLES = [
  ['Admin', [['Admin User', 'Administrator', 'admin', 'admin123']]],
  ['Agent', [['Asha', 'Support agent', 'agent', 'agent123'], ['Kiran', 'Support agent', 'agent2', 'agent123']]],
  ['Engineer', [
    ['Rahul', 'Payments, Database', 'rahul', 'rahul123'],
    ['Priya', 'Senior · Core Banking, Database, Payments', 'priya', 'priya123'],
    ['Amit', 'Network, Infra', 'amit', 'amit123'],
    ['Sneha', 'Application, Security', 'sneha', 'sneha123'],
    ['Vikram', 'Senior · Security, Network, Core Banking, Infra', 'vikram', 'vikram123'],
    ['Neha', 'Application, Payments', 'neha', 'neha123'],
  ]],
  ['Customer', [
    ['Anita Sharma', 'Customer', 'customer', 'customer123'], ['Ravi Verma', 'Customer', 'ravi', 'ravi123'],
    ['Meera Iyer', 'Customer', 'meera', 'meera123'], ["John D'Souza", 'Customer', 'john', 'john123'],
  ]],
];

// Decorative illustration of the product: ticket list, priority tree, chart and alerts (no real data).
function Illustration() {
  const sev = ['#dc2626', '#ea580c', '#d97706', '#0284c7'];
  return (
    <svg viewBox="0 0 520 380" className="w-full max-w-xl" role="img" aria-label="Incident dashboard illustration">
      <rect x="58" y="52" width="440" height="300" rx="18" fill="#e2e8f0" />
      <rect x="36" y="30" width="440" height="300" rx="18" fill="#ffffff" stroke="#cbd5e1" />
      <circle cx="62" cy="54" r="5" fill="#fca5a5" /><circle cx="78" cy="54" r="5" fill="#fcd34d" /><circle cx="94" cy="54" r="5" fill="#86efac" />
      <rect x="120" y="48" width="150" height="12" rx="6" fill="#f1f5f9" />
      <line x1="36" y1="76" x2="476" y2="76" stroke="#e2e8f0" />

      {/* ticket list */}
      {sev.map((c, i) => (
        <g key={i} transform={`translate(54 ${92 + i * 58})`}>
          <rect width="226" height="46" rx="10" fill="#f8fafc" stroke="#e2e8f0" />
          <rect x="12" y="15" width="34" height="16" rx="8" fill={c} />
          <rect x="58" y="14" width={96 - i * 8} height="7" rx="3.5" fill="#94a3b8" />
          <rect x="58" y="27" width={140 - i * 14} height="6" rx="3" fill="#cbd5e1" />
          <circle cx="206" cy="23" r="9" fill="#e2e8f0" />
        </g>
      ))}

      {/* priority tree */}
      <g stroke="#cbd5e1" strokeWidth="2">
        <line x1="378" y1="112" x2="338" y2="150" /><line x1="378" y1="112" x2="418" y2="150" />
        <line x1="338" y1="150" x2="316" y2="188" /><line x1="338" y1="150" x2="360" y2="188" />
        <line x1="418" y1="150" x2="440" y2="188" />
      </g>
      <circle cx="378" cy="112" r="20" fill="#dc2626" />
      <circle cx="338" cy="150" r="16" fill="#ea580c" /><circle cx="418" cy="150" r="16" fill="#d97706" />
      <circle cx="316" cy="188" r="13" fill="#0284c7" /><circle cx="360" cy="188" r="13" fill="#0284c7" /><circle cx="440" cy="188" r="13" fill="#0284c7" />

      {/* bar chart */}
      <line x1="300" y1="300" x2="456" y2="300" stroke="#e2e8f0" />
      {[34, 58, 44, 72, 50, 86].map((h, i) => <rect key={i} x={304 + i * 26} y={300 - h} width="16" height={h} rx="3" fill={i === 5 ? '#0f172a' : '#cbd5e1'} />)}

      {/* floating badges */}
      <g transform="translate(452 22)"><circle r="22" fill="#0f172a" />
        <path d="M-7 5h14l-2-3v-5a5 5 0 0 0-10 0v5zM-2.5 9a2.5 2.5 0 0 0 5 0" fill="none" stroke="#fff" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" />
        <circle cx="9" cy="-10" r="5" fill="#ef4444" stroke="#fff" strokeWidth="2" /></g>
      <g transform="translate(40 330)"><circle r="20" fill="#059669" stroke="#fff" strokeWidth="3" />
        <path d="M-8 0l5 5 11-11" fill="none" stroke="#fff" strokeWidth="3" strokeLinecap="round" strokeLinejoin="round" /></g>
    </svg>
  );
}

export default function Login() {
  const { login, register: signup } = useAuth();
  const nav = useNavigate();
  const [mode, setMode] = useState('login');
  const [error, setError] = useState('');
  const [role, setRole] = useState('Admin');
  const [picked, setPicked] = useState('');
  const { register, handleSubmit, reset, setValue, formState: { isSubmitting } } = useForm();

  const onSubmit = async (v) => {
    setError('');
    try {
      const u = mode === 'login' ? await login(v.username, v.password) : await signup(v);
      nav(HOME[u.role]);
    } catch (e) { setError(errMsg(e)); }
  };

  const switchMode = () => { setError(''); setPicked(''); reset(); setMode(mode === 'login' ? 'register' : 'login'); };
  const fill = (u, p) => { setError(''); setMode('login'); setPicked(u); setValue('username', u); setValue('password', p); };
  const users = ROLES.find((r) => r[0] === role)[1];

  return (
    <div className="min-h-full grid lg:grid-cols-2">
      {/* brand side */}
      <div className="hidden lg:flex flex-col items-center justify-center gap-8 bg-slate-100 border-r border-slate-200 p-12">
        <div className="text-center">
          <div className="inline-flex items-center gap-3 text-6xl font-extrabold tracking-tight text-slate-900"><Radar size={52} className="text-slate-800" strokeWidth={2.2} /> SmartDesk</div>
          <div className="text-3xl font-bold text-slate-500 mt-1">Pro</div>
          <p className="mt-4 text-lg text-slate-600">Incident management for banking operations</p>
        </div>
        <Illustration />
      </div>

      {/* login side */}
      <div className="flex flex-col bg-white min-h-full">
        <div className="flex justify-end px-6 h-14 items-center">
          <Link to="/monitoring" className="inline-flex items-center gap-1.5 text-sm text-slate-600 hover:text-slate-900"><Activity size={14} /> Monitoring console</Link>
        </div>
        <main className="flex-1 flex items-center justify-center px-6 pb-8">
          <div className="w-full max-w-md space-y-4">
            <div className="mb-2">
              <div className="lg:hidden flex items-center gap-2 text-3xl font-extrabold text-slate-900 mb-4"><Radar size={30} /> SmartDesk <span className="font-bold text-slate-500">Pro</span></div>
              <h1 className="text-2xl font-semibold text-slate-900">{mode === 'login' ? 'Sign in' : 'Create your account'}</h1>
              <p className="text-sm text-slate-500 mt-1">{mode === 'login' ? 'Enter your credentials to continue.' : 'Register as a customer to raise and track tickets.'}</p>
            </div>

          <form onSubmit={handleSubmit(onSubmit)} className="space-y-4">
            {mode === 'register' && (
              <>
                <div><label className="label">Full name</label><input className="input" {...register('fullName', { required: true })} /></div>
                <div className="grid grid-cols-2 gap-3">
                  <div><label className="label">Email</label><input className="input" type="email" {...register('email')} /></div>
                  <div><label className="label">Phone</label><input className="input" {...register('phone')} /></div>
                </div>
              </>
            )}
            <div><label className="label">Username</label><input className="input" autoComplete="username" {...register('username', { required: true })} /></div>
            <div><label className="label">Password</label><input className="input" type="password" autoComplete={mode === 'login' ? 'current-password' : 'new-password'} {...register('password', { required: true })} /></div>
            {error && <div className="text-sm text-red-700 bg-red-50 border border-red-200 rounded-md px-3 py-2">{error}</div>}
            <button disabled={isSubmitting} className="w-full rounded-md bg-slate-900 hover:bg-slate-800 text-white text-sm font-medium py-2.5 transition disabled:opacity-50">
              {isSubmitting ? 'Please wait…' : mode === 'login' ? 'Sign in' : 'Create account'}
            </button>
            <div className="text-sm text-slate-600 text-center">
              {mode === 'login' ? 'New customer?' : 'Already registered?'}{' '}
              <button type="button" className="font-medium text-slate-900 underline underline-offset-2" onClick={switchMode}>{mode === 'login' ? 'Create an account' : 'Sign in'}</button>
            </div>
          </form>

          {mode === 'login' && (
            <div className="bg-white border border-slate-200 rounded-lg shadow-sm">
              <div className="px-4 pt-3 pb-2 flex items-center justify-between">
                <span className="text-xs font-semibold uppercase tracking-wide text-slate-500">Quick sign-in</span>
                <span className="text-xs text-slate-400">Select a user to fill the form</span>
              </div>
              <div className="flex border-b border-slate-200 px-2">
                {ROLES.map(([r]) => (
                  <button key={r} type="button" onClick={() => setRole(r)}
                    className={`px-3 py-2 text-sm font-medium -mb-px border-b-2 transition ${role === r ? 'border-slate-900 text-slate-900' : 'border-transparent text-slate-500 hover:text-slate-800'}`}>{r}</button>
                ))}
              </div>
              <ul className="divide-y divide-slate-100 max-h-64 overflow-y-auto">
                {users.map(([name, detail, u, p]) => (
                  <li key={u}>
                    <button type="button" onClick={() => fill(u, p)}
                      className={`w-full text-left px-4 py-2.5 flex items-center justify-between gap-3 hover:bg-slate-50 ${picked === u ? 'bg-slate-100' : ''}`}>
                      <span className="min-w-0">
                        <span className="block text-sm font-medium text-slate-900">{name}</span>
                        <span className="block text-xs text-slate-500 truncate">{detail}</span>
                      </span>
                      <span className="font-mono text-xs text-slate-500 shrink-0">{u}</span>
                    </button>
                  </li>
                ))}
              </ul>
            </div>
          )}
          </div>
        </main>
      </div>
    </div>
  );
}
