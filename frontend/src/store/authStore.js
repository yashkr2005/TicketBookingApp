import { create } from 'zustand';
import { authService } from '../services/authService';

let storedUser = null;
try {
  const raw = localStorage.getItem('tatkal_user');
  if (raw) storedUser = JSON.parse(raw);
} catch (e) {
  localStorage.removeItem('tatkal_user');
}

export const useAuthStore = create((set) => ({
  user: storedUser,

  login: async (email, password) => {
    const { data } = await authService.login(email, password);
    if (data?.status === 'MFA_REQUIRED') {
      return data;
    }
    // Cookie is set by the backend; fetch the profile to populate client state.
    const profile = await authService.me();
    localStorage.setItem('tatkal_user', JSON.stringify(profile.data));
    set({ user: profile.data });
    return { status: 'SUCCESS', user: profile.data };
  },

  verifyMfa: async (preAuthToken, code) => {
    await authService.verifyMfa(preAuthToken, code);
    const profile = await authService.me();
    localStorage.setItem('tatkal_user', JSON.stringify(profile.data));
    set({ user: profile.data });
    return { status: 'SUCCESS', user: profile.data };
  },
  register: async (payload) => {
    const { data } = await authService.register(payload);
    localStorage.setItem('tatkal_user', JSON.stringify(data.user));
    set({ user: data.user });
    return data;
  },

  logout: async () => {
    try { await authService.logout(); } catch (e) { /* ignore */ }
    localStorage.removeItem('tatkal_user');
    set({ user: null });
  },
}));