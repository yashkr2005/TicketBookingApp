import { useEffect } from 'react';
import StatusBadge from '../components/StatusBadge';
import Button from '../components/Button';
import { useBookingStore } from '../store/bookingStore';
import { formatCurrency } from '../utils/formatCurrency';

export default function Dashboard() {
  const { bookings, loading, error, loadMyBookings } = useBookingStore();

  useEffect(() => {
    loadMyBookings();
  }, []);

  if (loading) return <p className="muted">Loading…</p>;

  return (
    <div className="card">
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
        <h3>My Bookings</h3>
        <Button variant="ghost" onClick={loadMyBookings}>Refresh</Button>
      </div>
      {error && <p className="error">{error}</p>}
      {bookings.length === 0 ? (
        <p className="muted">No bookings yet. Search for a train to get started.</p>
      ) : (
        <table>
          <thead>
            <tr>
              <th>PNR</th>
              <th>Train</th>
              <th>Date</th>
              <th>Coach</th>
              <th>Quota</th>
              <th>Seats</th>
              <th>Fare</th>
              <th>Status</th>
            </tr>
          </thead>
          <tbody>
            {bookings.map((b) => (
              <tr key={b.pnr}>
                <td><strong>{b.pnr}</strong></td>
                <td>#{b.trainId}</td>
                <td>{b.travelDate}</td>
                <td>{b.coachClass}</td>
                <td><span className={`badge badge-${b.quotaType}`}>{b.quotaType}</span></td>
                <td>{b.seats}</td>
                <td>{b.fare ? formatCurrency(b.fare) : '—'}</td>
                <td><StatusBadge status={b.status} /></td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </div>
  );
}