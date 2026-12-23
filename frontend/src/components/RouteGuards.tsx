import { Navigate, Outlet, useLocation } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';
import type { Role } from '../api/types';
import { Spinner } from './ui';

/** Everything inside needs a signed-in user. Remembers where they were going so login can send them back. */
export function RequireAuth() {
  const { state } = useAuth();
  const location = useLocation();
  if (state.status === 'loading') {
    return <Spinner label="Opening your vault" />;
  }
  if (state.status === 'anonymous') {
    return <Navigate to="/login" replace state={{ from: location.pathname }} />;
  }
  return <Outlet />;
}

/** The server enforces roles; this only hides pages that would answer 403 anyway. */
export function RequireRole({ role }: { role: Role }) {
  const { state } = useAuth();
  if (state.status !== 'authenticated') return null;
  if (state.user.role !== role) {
    return <Navigate to={state.user.role === 'ADMIN' ? '/admin' : '/'} replace />;
  }
  return <Outlet />;
}

/** Login and register pages bounce a signed-in user to their home page. */
export function GuestOnly() {
  const { state } = useAuth();
  if (state.status === 'loading') {
    return <Spinner label="Opening your vault" />;
  }
  if (state.status === 'authenticated') {
    return <Navigate to={state.user.role === 'ADMIN' ? '/admin' : '/'} replace />;
  }
  return <Outlet />;
}
