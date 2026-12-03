import apiClient from './apiClient';

export const trainService = {
  /** GET /api/trains?source=&destination= */
  search: (params) => apiClient.get('/trains', { params }),
  /** GET /api/trains/{id} */
  getById: (id) => apiClient.get(`/trains/${id}`),
  /** GET /api/trains/{id}/availability?date=yyyy-MM-dd - all coach/quota partitions */
  availability: (id, date) => apiClient.get(`/trains/${id}/availability`, { params: { date } }),
};