import { useState } from 'react';
import { Link, NavLink, Outlet } from 'react-router-dom';
import { useAuth, useUser } from '../auth/AuthContext';

export function Layout() {
  const user = useUser();
  const { logout } = useAuth();
  const [leaving, setLeaving] = useState(false);

  async function signOut() {
    setLeaving(true);
    await logout();
  }

  return (
    <>
      <a className="skip-link" href="#main">
        Skip to content
      </a>
      <header className="topbar">
        <div className="topbar-inner">
          <Link to="/" className="brand" aria-label="VaultCore home">
            <span className="brand-mark" aria-hidden="true" />
            VaultCore
          </Link>
          <nav className="nav" aria-label="Main">
            {user.role === 'CUSTOMER' && (
              <>
                <NavLink to="/" end>
                  Accounts
                </NavLink>
                <NavLink to="/send">Send money</NavLink>
              </>
            )}
            {user.role === 'ADMIN' && <NavLink to="/admin">Admin</NavLink>}
          </nav>
          <div className="who">
            <span className="who-email" title={user.email}>
              {user.email}
            </span>
            <button type="button" className="button button-quiet" onClick={signOut} disabled={leaving}>
              Sign out
            </button>
          </div>
        </div>
      </header>
      <main id="main" className="page">
        <Outlet />
      </main>
    </>
  );
}
