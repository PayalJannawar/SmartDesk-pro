import { useEffect, useRef, useState } from 'react';
import { Paperclip, Send, Lock } from 'lucide-react';
import api, { errMsg } from '../api.js';
import { useTopic } from '../ws.js';
import { toast, fmtTime } from './ui.jsx';
import { useAuth } from '../auth.jsx';

/** Real-time chat between Customer and Support Agent for one ticket. Closed automatically once the ticket is resolved. */
export default function ChatPanel({ incidentId }) {
  const { user } = useAuth();
  const [chat, setChat] = useState({ messages: [], closed: false });
  const [text, setText] = useState('');
  const [file, setFile] = useState(null);
  const box = useRef(null);

  const load = () => api.get(`/api/chat/${incidentId}`).then((r) => setChat(r.data)).catch((e) => toast(errMsg(e), 'error'));
  useEffect(() => { load(); }, [incidentId]);
  useTopic(`/topic/chat/${incidentId}`, (m) => setChat((c) => (c.messages.some((x) => x.id === m.id) ? c : { ...c, messages: [...c.messages, m] })));
  useTopic('/topic/incidents', (e) => { if (e.id === incidentId) load(); });
  useEffect(() => { box.current?.scrollTo(0, box.current.scrollHeight); }, [chat.messages.length]);

  const send = async (e) => {
    e.preventDefault();
    if (!text.trim() && !file) return;
    const fd = new FormData();
    fd.append('message', text);
    if (file) fd.append('file', file);
    try {
      await api.post(`/api/chat/${incidentId}`, fd);
      setText('');
      setFile(null);
    } catch (err) { toast(errMsg(err), 'error'); }
  };

  const mine = (m) => m.senderRole === user.role || (user.role === 'ADMIN' && m.senderRole === 'SUPPORT_AGENT');

  return (
    <div className="border border-slate-200 rounded-xl overflow-hidden">
      <div className="bg-white px-3 py-2 text-sm font-semibold flex items-center justify-between">
        Chat with {user.role === 'CUSTOMER' ? 'support' : 'customer'}
        {chat.closed && <span className="badge bg-slate-200 text-slate-700"><Lock size={12} className="mr-1" /> Conversation closed</span>}
      </div>
      <div ref={box} className="h-64 overflow-y-auto p-3 space-y-2 bg-slate-50">
        {chat.messages.length === 0 && <div className="text-slate-500 text-sm text-center mt-8">No messages yet</div>}
        {chat.messages.map((m) => (
          <div key={m.id} className={`flex ${mine(m) ? 'justify-end' : 'justify-start'}`}>
            <div className={`max-w-[80%] rounded-xl px-3 py-2 text-sm ${mine(m) ? 'bg-indigo-600 text-white' : 'bg-slate-100'}`}>
              <div className="text-[10px] opacity-70 mb-0.5">{m.senderName} · {fmtTime(m.createdAt)}</div>
              {m.message}
              {m.attachmentUrl && (
                /^image\//.test(m.attachmentType || '')
                  ? <a href={m.attachmentUrl} target="_blank" rel="noreferrer"><img src={m.attachmentUrl} alt={m.attachmentName} className="mt-2 rounded max-h-40" /></a>
                  : <a className="block mt-1 underline text-xs" href={m.attachmentUrl} target="_blank" rel="noreferrer">📎 {m.attachmentName}</a>
              )}
            </div>
          </div>
        ))}
      </div>
      {chat.closed ? (
        <div className="p-3 text-xs text-slate-500 bg-white">The ticket is resolved, so this conversation is closed.</div>
      ) : (
        <form onSubmit={send} className="flex gap-2 p-2 bg-white items-center">
          <label className="btn cursor-pointer" title="Attach screenshot">
            <Paperclip size={14} />
            <input type="file" accept="image/*,.pdf" className="hidden" onChange={(e) => setFile(e.target.files[0] || null)} />
          </label>
          <input className="input" placeholder={file ? `📎 ${file.name} - add a message (optional)` : 'Type a message…'} value={text} onChange={(e) => setText(e.target.value)} />
          <button className="btn btn-primary" type="submit"><Send size={14} /></button>
        </form>
      )}
    </div>
  );
}
