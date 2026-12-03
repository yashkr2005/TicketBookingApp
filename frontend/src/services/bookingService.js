import apiClient from './apiClient';

export const bookingService = {
  /**
   * POST /api/bookings
   * GENERAL quota returns 200 (sync confirmed); TATKAL returns 202 (queued).
   * The response body carries { accepted: true } when async.
   */
  createBooking: (payload) => apiClient.post('/bookings', payload),
  /** GET /api/bookings/{pnr} - poll until status != PENDING */
  getByPnr: (pnr) => apiClient.get(`/bookings/${pnr}`),
  /** GET /api/bookings - current user's bookings */
  myBookings: () => apiClient.get('/bookings'),
};