import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import Button from '../components/Button';
import Modal from '../components/Modal';
import { useBookingStore } from '../store/bookingStore';
import { useAuth } from '../hooks/useAuth';
import { useCountdown } from '../hooks/useCountdown';
import { formatDate } from '../utils/formatDate';

export default function Home() {
  const navigate = useNavigate();
  const { isAuthenticated, login, register } = useAuth();
  const { trains, loading, error, searchTrains } = useBookingStore();
  const { hours, minutes, seconds, isOpen } = useCountdown();

  const [source, setSource] = useState('Mumbai');
  const [destination, setDestination] = useState('Delhi');
  const [date, setDate] = useState(formatDate(new Date(Date.now() + 86_400_000)));
  const [showAuth, setShowAuth] = useState(false);
  const [authMode, setAuthMode] = useState('login');
  const [form, setForm] = useState({ name: '', email: '', phone: '', password: '' });
  const [authError, setAuthError] = useState(null);

  const handleSearch = (e) => {
    e.preventDefault();
    searchTrains(source, destination);
  };

  const submitAuth = async (e) => {
    e.preventDefault();
    setAuthError(null);
    try {
      if (authMode === 'login') {
        await login(form.email, form.password);
      } else {
        await register(form);
      }
      setShowAuth(false);
    } catch (err) {
      setAuthError(err.response?.data?.message || 'Authentication failed');
    }
  };

  return (
    <div>
      {/* Tatkal window countdown banner */}
      <div className="card" style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
        <div>
          <strong>Tatkal Window</strong>
          <div className="muted">Opens daily at 10:00 AM</div>
        </div>
        <div className="countdown" style={{ fontSize: '1.4rem' }}>
          {isOpen ? 'OPEN' : `${String(hours).padStart(2, '0')}:${String(minutes).padStart(2, '0')}:${String(seconds).padStart(2, '0')}`}
        </div>
      </div>

      <div className="card">
        <h3>Search Trains</h3>
        <form className="form-grid" onSubmit={handleSearch}>
          <div>
            <label>From</label>
            <input value={source} onChange={(e) => setSource(e.target.value)} required />
          </div>
          <div>
            <label>To</label>
            <input value={destination} onChange={(e) => setDestination(e.target.value)} required />
          </div>
          <div>
            <label>Travel Date</label>
            <input type="date" value={date} onChange={(e) => setDate(e.target.value)} required />
          </div>
          <div style={{ display: 'flex', alignItems: 'flex-end' }}>
            <Button type="submit" disabled={loading}>{loading ? 'Searching…' : 'Search'}</Button>
          </div>
        </form>
        {error && <p className="error">{error}</p>}
      </div>

      {trains.length > 0 && (
        <div className="card">
          <h3>Available Trains</h3>
          <table>
            <thead>
              <tr>
                <th>Train</th>
                <th>Route</th>
                <th>Departs</th>
                <th></th>
              </tr>
            </thead>
            <tbody>
              {trains.map((t) => (
                <tr key={t.id}>
                  <td>
                    <strong>{t.name}</strong>
                    <div className="muted">{t.trainNumber}</div>
                  </td>
                  <td>{t.source} → {t.destination}</td>
                  <td>{new Date(t.departureTime).toLocaleString()}</td>
                  <td>
                    {isAuthenticated ? (
                      <Button onClick={() => navigate(`/booking?trainId=${t.id}&date=${date}&from=${encodeURIComponent(source)}&to=${encodeURIComponent(destination)}`)}>
                        Book
                      </Button>
                    ) : (
                      <Button variant="tatkal" onClick={() => { setAuthMode('login'); setShowAuth(true); }}>
                        Login to Book
                      </Button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {showAuth && (
        <Modal title={authMode === 'login' ? 'Login' : 'Register'} onClose={() => setShowAuth(false)}>
          <form onSubmit={submitAuth}>
            {authMode === 'register' && (
              <>
                <label>Name</label>
                <input value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} required />
                <label>Phone</label>
                <input value={form.phone} onChange={(e) => setForm({ ...form, phone: e.target.value })} />
              </>
            )}
            <label>Email</label>
            <input type="email" value={form.email} onChange={(e) => setForm({ ...form, email: e.target.value })} required />
            <label>Password</label>
            <input type="password" value={form.password} onChange={(e) => setForm({ ...form, password: e.target.value })} required minLength={6} />
            {authError && <p className="error">{authError}</p>}
            <div style={{ marginTop: 12, display: 'flex', gap: 8 }}>
              <Button type="submit">{authMode === 'login' ? 'Login' : 'Create Account'}</Button>
              <Button variant="ghost" onClick={() => setAuthMode(authMode === 'login' ? 'register' : 'login')}>
                {authMode === 'login' ? 'Need an account?' : 'Have an account?'}
              </Button>
            </div>
          </form>
        </Modal>
      )}
    </div>
  );
}