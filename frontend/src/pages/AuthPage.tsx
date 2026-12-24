import { useState, type FormEvent } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { ApiError } from '../api/client';
import { useAuth } from '../auth/AuthContext';
import { Field, Note } from '../components/ui';
import { useDocumentTitle } from '../hooks/useDocumentTitle';
import { describeError } from '../lib/errors';

const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

export function AuthPage({ mode }: { mode: 'login' | 'register' }) {
  useDocumentTitle(mode === 'login' ? 'Sign in' : 'Create an account');
  const { login, register } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const from = (location.state as { from?: string } | null)?.from ?? '/';
  const isRegister = mode === 'register';

  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [fieldErrors, setFieldErrors] = useState<{ email?: string; password?: string }>({});
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);

  async function submit(event: FormEvent) {
    event.preventDefault();
    const problems: { email?: string; password?: string } = {};
    if (!EMAIL.test(email.trim())) problems.email = 'Enter a valid email address.';
    if (isRegister ? password.length < 8 : password.length === 0) {
      problems.password = isRegister ? 'Use at least 8 characters.' : 'Enter your password.';
    }
    setFieldErrors(problems);
    setError(null);
    if (Object.keys(problems).length > 0) return;

    setBusy(true);
    try {
      if (isRegister) {
        await register(email.trim(), password);
      } else {
        await login(email.trim(), password);
      }
      navigate(from, { replace: true });
    } catch (e) {
      if (e instanceof ApiError && e.status === 400 && e.fieldErrors) {
        setFieldErrors({ email: e.fieldErrors.email, password: e.fieldErrors.password });
      } else {
        setError(e);
      }
      setBusy(false);
    }
  }

  return (
    <div className="auth">
      <section className="auth-aside" aria-hidden="true">
        <svg viewBox="0 0 240 240" className="auth-dial">
          <circle cx="120" cy="120" r="108" className="auth-dial-ring" />
          <circle cx="120" cy="120" r="70" className="auth-dial-ring" />
          {Array.from({ length: 48 }, (_, i) => (
            <line key={i} x1="120" y1="12" x2="120" y2={i % 4 === 0 ? 30 : 22} transform={`rotate(${i * 7.5} 120 120)`} className="auth-dial-tick" />
          ))}
          <circle cx="120" cy="120" r="9" className="auth-dial-hub" />
        </svg>
        <p className="auth-aside-line">Every rupee that moves is written down twice.</p>
      </section>

      <section className="auth-main">
        <h1>{isRegister ? 'Open your vault' : 'Sign in'}</h1>
        <p className="lede">
          {isRegister
            ? 'Create a customer account. You can open a bank account in INR, USD or EUR right after.'
            : 'Welcome back. Your accounts are one step away.'}
        </p>

        <form onSubmit={submit} noValidate className="stack">
          <Field id="email" label="Email" error={fieldErrors.email}>
            <input
              id="email"
              type="email"
              autoComplete="email"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              aria-invalid={Boolean(fieldErrors.email)}
              aria-describedby={fieldErrors.email ? 'email-error' : undefined}
              autoFocus
            />
          </Field>
          <Field
            id="password"
            label="Password"
            hint={isRegister ? 'At least 8 characters.' : undefined}
            error={fieldErrors.password}
          >
            <input
              id="password"
              type="password"
              autoComplete={isRegister ? 'new-password' : 'current-password'}
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              aria-invalid={Boolean(fieldErrors.password)}
              aria-describedby={fieldErrors.password ? 'password-error' : undefined}
            />
          </Field>

          {error != null && (
            <Note tone="error" role="alert">
              {error instanceof ApiError && error.status === 409 ? 'That email already has an account. Sign in instead.' : describeError(error)}
            </Note>
          )}

          <button type="submit" className="button button-primary" disabled={busy}>
            {busy ? (isRegister ? 'Creating account…' : 'Signing in…') : isRegister ? 'Create account' : 'Sign in'}
          </button>
        </form>

        <p className="auth-switch">
          {isRegister ? (
            <>
              Already have an account? <Link to="/login">Sign in</Link>
            </>
          ) : (
            <>
              New to VaultCore? <Link to="/register">Create an account</Link>
            </>
          )}
        </p>
      </section>
    </div>
  );
}

