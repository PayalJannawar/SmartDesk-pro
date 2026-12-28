import { Navigate, Route, Routes } from 'react-router-dom';
import { HOME, useAuth } from './auth.jsx';
import { Toaster } from './components/ui.jsx';
import Login from './pages/Login.jsx';
import Monitoring from './pages/Monitoring.jsx';
import CustomerPortal from './pages/CustomerPortal.jsx';
import AgentPortal from './pages/AgentPortal.jsx';
import EngineerPortal from './pages/EngineerPortal.jsx';
import AdminPortal from './pages/AdminPortal.jsx';

function Guard({ role, children }) {
  const { user } = useAuth();
  if (!user) return <Navigate to="/login" replace />;
  if (user.role !== role && user.role !== 'ADMIN') return <Navigate to={HOME[user.role]} replace />;
  return children;
}

export default function App() {
  const { user } = useAuth();
  return (
    <>
      <Toaster />
      <Routes>
        <Route path="/" element={<Navigate to={user ? HOME[user.role] : '/login'} replace />} />
        <Route path="/login" element={<Login />} />
        <Route path="/monitoring" element={<Monitoring />} />
        <Route path="/customer" element={<Guard role="CUSTOMER"><CustomerPortal /></Guard>} />
        <Route path="/agent" element={<Guard role="SUPPORT_AGENT"><AgentPortal /></Guard>} />
        <Route path="/engineer" element={<Guard role="ENGINEER"><EngineerPortal /></Guard>} />
        <Route path="/admin" element={<Guard role="ADMIN"><AdminPortal /></Guard>} />
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </>
  );
}
