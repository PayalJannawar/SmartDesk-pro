import axios from 'axios';

const api = axios.create({ baseURL: '' });

api.interceptors.request.use((cfg) => {
  const t = localStorage.getItem('sd_token');
  if (t) cfg.headers.Authorization = `Bearer ${t}`;
  return cfg;
});

api.interceptors.response.use(
  (r) => r,
  (err) => {
    const url = err.config?.url || '';
    if (err.response?.status === 401 && !url.includes('/api/auth/login')) {
      localStorage.removeItem('sd_token');
      localStorage.removeItem('sd_user');
      if (!window.location.pathname.startsWith('/login') && !window.location.pathname.startsWith('/monitoring'))
        window.location.href = '/login';
    }
    return Promise.reject(err);
  }
);

export const errMsg = (e) => e?.response?.data?.error || e?.response?.data?.message || e?.message || 'Request failed';

/** Download a binary response (PDF / Excel export) with the auth header. */
export async function download(url, filename) {
  const r = await api.get(url, { responseType: 'blob' });
  const a = document.createElement('a');
  a.href = URL.createObjectURL(r.data);
  a.download = filename;
  a.click();
  URL.revokeObjectURL(a.href);
}

export default api;
