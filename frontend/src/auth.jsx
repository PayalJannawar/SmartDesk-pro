import { createContext, useContext, useState, useCallback } from 'react';
import api from './api.js';

const Ctx = createContext(null);
export const useAuth = () => useContext(Ctx);

export const HOME = { ADMIN: '/admin', SUPPORT_AGENT: '/agent', ENGINEER: '/engineer', CUSTOMER: '/customer' };

export function AuthProvider({ children }) {
  const [user, setUser] = useState(() => {
    try { return JSON.parse(localStorage.getItem('sd_user')); } catch { return null; }
  });

  const store = (data) => {
    localStorage.setItem('sd_token', data.token);
    localStorage.setItem('sd_user', JSON.stringify(data.user));
    setUser(data.user);
    return data.user;
  };

  const login = useCallback(async (username, password) => store((await api.post('/api/auth/login', { username, password })).data), []);
  const register = useCallback(async (body) => store((await api.post('/api/auth/register', body)).data), []);
  const logout = useCallback(() => {
    localStorage.removeItem('sd_token');
    localStorage.removeItem('sd_user');
    setUser(null);
  }, []);

  return <Ctx.Provider value={{ user, login, register, logout }}>{children}</Ctx.Provider>;
}
