import { create } from 'zustand';
import { trainService } from '../services/trainService';
import { bookingService } from '../services/bookingService';

/**
 * Booking state: train search, seat availability (per coach/quota partition),
 * booking submission and the TATKAL async confirmation poll.
 */
export const useBookingStore = create((set, get) => ({
  trains: [],
  availability: [],
  bookings: [],
  lastBooking: null,
  loading: false,
  error: null,

  searchTrains: async (source, destination) => {
    set({ loading: true, error: null });
    try {
      const { data } = await trainService.search({ source, destination });
      set({ trains: data, loading: false });
    } catch (err) {
      set({ error: err.response?.data?.message || 'Search failed', loading: false });
    }
  },

  loadAvailability: async (trainId, date) => {
    set({ loading: true, error: null, availability: [] });
    try {
      const { data } = await trainService.availability(trainId, date);
      set({ availability: data, loading: false });
    } catch (err) {
      set({ error: err.response?.data?.message || 'Availability check failed', loading: false });
    }
  },

  book: async (payload) => {
    set({ loading: true, error: null, lastBooking: null });
    try {
      const { data } = await bookingService.createBooking(payload);
      set({ lastBooking: data, loading: false });
      return data;
    } catch (err) {
      set({ error: err.response?.data?.message || 'Booking failed', loading: false });
      throw err;
    }
  },

  /** Poll a PENDING Tatkal booking until CONFIRMED/FAILED (async slow path). */
  pollBooking: async (pnr) => {
    try {
      const { data } = await bookingService.getByPnr(pnr);
      set({ lastBooking: data });
      return data;
    } catch {
      return null;
    }
  },

  loadMyBookings: async () => {
    set({ loading: true, error: null });
    try {
      const { data } = await bookingService.myBookings();
      set({ bookings: data, loading: false });
    } catch (err) {
      set({ error: err.response?.data?.message || 'Could not load bookings', loading: false });
    }
  },

  clearLastBooking: () => set({ lastBooking: null }),
}));