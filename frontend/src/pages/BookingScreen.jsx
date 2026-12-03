import { useEffect, useRef, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import Button from '../components/Button';
import Modal from '../components/Modal';
import StatusBadge from '../components/StatusBadge';
import { useBookingStore } from '../store/bookingStore';
import { useAuth } from '../hooks/useAuth';
import { useCountdown } from '../hooks/useCountdown';
import { formatCurrency } from '../utils/formatCurrency';

const COACHES = [
  { code: 'SL', label: 'Sleeper' },
  { code: 'THREE_A', label: 'AC 3-Tier' },
  { code: 'TWO_A', label: 'AC 2-Tier' },
  { code: 'ONE_A', label: 'AC 1st' },
];

/**
 * Booking screen: pick coach class + quota, then submit.
 *  - GENERAL: synchronous, 200 OK with CONFIRMED.
 *  - TATKAL: 202 Accepted (accepted=true) -> poll PNR until CONFIRMED/FAILED.
 */
export default function BookingScreen() {
  const [params] = useSearchParams();
  const trainId = Number(params.get('trainId'));
  const date = params.get('date');
  const boardingStation = params.get('from') || null;
  const alightingStation = params.get('to') || null;
  const { user } = useAuth();
  const { hours, minutes, seconds } = useCountdown();

  const {
    availability, loading, error, lastBooking,
    loadAvailability, book, pollBooking, clearLastBooking,
  } = useBookingStore();

  const [coachClass, setCoachClass] = useState('SL');
  const [quotaType, setQuotaType] = useState('GENERAL');
  const [seats, setSeats] = useState(1);
  const [showResult, setShowResult] = useState(false);
  const pollRef = useRef(null);

  useEffect(() => {
    if (trainId && date) loadAvailability(trainId, date);
    return () => clearLastBooking();
  }, [trainId, date]);

  // Async confirmation poll for Tatkal bookings (max 30s)
  useEffect(() => {
    if (lastBooking?.accepted && lastBooking?.status === 'PENDING') {
      let attempts = 0;
      pollRef.current = setInterval(async () => {
        attempts += 1;
        const updated = await pollBooking(lastBooking.pnr);
        if (updated && updated.status !== 'PENDING') {
          clearInterval(pollRef.current);
        } else if (attempts >= 15) {
          clearInterval(pollRef.current);
        }
      }, 2000);
      return () => clearInterval(pollRef.current);
    }
  }, [lastBooking?.accepted, lastBooking?.status]);

  const selected = availability.find(
    (a) => a.coachClass === coachClass && a.quotaType === quotaType
  );

  const handleBook = async () => {
    clearLastBooking();
    try {
      const result = await book({ trainId, travelDate: date, coachClass, quotaType, seats, boardingStation, alightingStation });

      setShowResult(true);
      return result;
    } catch {
      setShowResult(true); // error shown from store
    }
  };

  if (!trainId || !date) {
    return <p className="error">Missing train or date. Search for a train first.</p>;
  }

  return (
    <div>
      <div className="card">
        <h3>Book Tickets</h3>
        <p className="muted">Train #{trainId} · {date}{boardingStation || alightingStation ? ` · ${boardingStation || 'origin'} → ${alightingStation || 'destination'}` : ''}</p>

        <div className="form-grid" style={{ marginBottom: 12 }}>
          <div>
            <label>Coach Class</label>
            <select value={coachClass} onChange={(e) => setCoachClass(e.target.value)}>
              {COACHES.map((c) => <option key={c.code} value={c.code}>{c.label}</option>)}
            </select>
          </div>
          <div>
            <label>Quota</label>
            <select value={quotaType} onChange={(e) => setQuotaType(e.target.value)}>
              <option value="GENERAL">General (instant confirm)</option>
              <option value="TATKAL">Tatkal (async confirm)</option>
            </select>
          </div>
          <div>
            <label>Seats</label>
            <select value={seats} onChange={(e) => setSeats(Number(e.target.value))}>
              {[1, 2, 3, 4, 5, 6].map((n) => <option key={n} value={n}>{n}</option>)}
            </select>
          </div>
        </div>

        {selected && (
          <p>
            <strong>{formatCurrency(selected.fare)}</strong> per seat ·{' '}
            <span className={selected.seatsAvailable > 0 ? 'muted' : 'error'}>
              {selected.seatsAvailable > 0 ? `${selected.seatsAvailable} seat(s) left (${selected.source})` : 'SOLD OUT'}
            </span>
          </p>
        )}

        {quotaType === 'TATKAL' && (
          <p className="muted">
            Tatkal window countdown: <span className="countdown">{String(hours).padStart(2, '0')}:{String(minutes).padStart(2, '0')}:{String(seconds).padStart(2, '0')}</span>
          </p>
        )}

        {error && <p className="error">{error}</p>}

        <Button
          variant={quotaType === 'TATKAL' ? 'tatkal' : 'primary'}
          disabled={loading || !selected || selected.seatsAvailable < seats}
          onClick={handleBook}
        >
          {loading ? 'Processing…' : quotaType === 'TATKAL' ? 'Book Tatkal' : 'Book Now'}
        </Button>
      </div>

      {showResult && lastBooking && (
        <Modal title="Booking Result" onClose={() => { setShowResult(false); clearLastBooking(); }}>
          <p>PNR: <strong>{lastBooking.pnr}</strong></p>
          <p>Status: <StatusBadge status={lastBooking.status} /></p>
          {lastBooking.accepted && lastBooking.status === 'PENDING' && (
            <div className="success-banner">
              Queued via Kafka (202 Accepted). Confirmation is processed asynchronously —
              this dialog will update automatically.
            </div>
          )}
          {lastBooking.status === 'CONFIRMED' && (
            <div className="success-banner">Booking confirmed! {formatCurrency(lastBooking.fare)} total.</div>
          )}
          {lastBooking.status === 'FAILED' && (
            <p className="error">Booking failed: {lastBooking.message || 'quota exhausted'}</p>
          )}
          <p className="muted">Booking for {user?.name}</p>
        </Modal>
      )}
    </div>
  );
}