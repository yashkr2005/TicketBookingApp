import apiClient from './apiClient';

export const authService = {
  login: (email, password) => apiClient.post('/auth/login', { email, password }),
  verifyMfa: (preAuthToken, code) => apiClient.post('/auth/login/mfa', { preAuthToken, code }),
  setupMfa: () => apiClient.post('/auth/mfa/setup'),
  enableMfa: (code) => apiClient.post('/auth/mfa/verify', { code }),
  register: (payload) => apiClient.post('/auth/register', payload),
  logout: () => apiClient.post('/auth/logout'),
  me: () => apiClient.get('/users/me'),
};