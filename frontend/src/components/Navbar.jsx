import { Link } from 'react-router-dom';
import { useAuth } from '../hooks/useAuth';

export default function Navbar() {
  const { user, isAuthenticated, logout } = useAuth();
  return (
    <nav className="navbar">
      <Link to="/" className="brand">🚉 Tatkal Booking</Link>
      <div className="links">
        <Link to="/">Search</Link>
        {isAuthenticated && <Link to="/dashboard">My Bookings</Link>}
        {isAuthenticated ? (
          <>
            <span className="muted">{user?.name}</span>
            <button className="btn btn-ghost" onClick={logout}>Logout</button>
          </>
        ) : (
          <span className="muted">Login to book</span>
        )}
      </div>
    </nav>
  );
}