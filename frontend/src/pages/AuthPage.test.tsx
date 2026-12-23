import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { session } from '../api/session';
import { AuthProvider } from '../auth/AuthContext';
import { AuthPage } from './AuthPage';

const json = (body: unknown, status = 200, headers: Record<string, string> = {}) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', ...headers } });

const fetchMock = vi.fn<typeof fetch>();

function renderLogin() {
  return render(
    <MemoryRouter initialEntries={['/login']}>
      <AuthProvider>
        <Routes>
          <Route path="/login" element={<AuthPage mode="login" />} />
          <Route path="/" element={<p>Home screen</p>} />
        </Routes>
      </AuthProvider>
    </MemoryRouter>,
  );
}

beforeEach(() => {
  fetchMock.mockReset();
  vi.stubGlobal('fetch', fetchMock);
  session.clear();
  sessionStorage.clear();
});
afterEach(() => vi.unstubAllGlobals());

describe('AuthPage (login)', () => {
  it('validates before calling the server', async () => {
    const user = userEvent.setup();
    renderLogin();
    await user.click(await screen.findByRole('button', { name: 'Sign in' }));

    expect(screen.getByText('Enter a valid email address.')).toBeInTheDocument();
    expect(screen.getByText('Enter your password.')).toBeInTheDocument();
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it('signs in, stores the refresh token and opens the app', async () => {
    const user = userEvent.setup();
    fetchMock
      .mockResolvedValueOnce(json({ accessToken: 'a', refreshToken: 'r', tokenType: 'Bearer', expiresInSeconds: 900 }))
      .mockResolvedValueOnce(json({ id: 'u1', email: 'a@b.co', role: 'CUSTOMER' }));
    renderLogin();

    await user.type(await screen.findByLabelText('Email'), 'a@b.co');
    await user.type(screen.getByLabelText('Password'), 'secret-pass');
    await user.click(screen.getByRole('button', { name: 'Sign in' }));

    expect(await screen.findByText('Home screen')).toBeInTheDocument();
    expect(session.refreshToken).toBe('r');
  });

  it('shows the server message for wrong credentials and the wait time when rate limited', async () => {
    const user = userEvent.setup();
    fetchMock
      .mockResolvedValueOnce(json({ status: 401, message: 'Invalid email or password' }, 401))
      .mockResolvedValueOnce(json({ status: 429, message: 'Too many requests' }, 429, { 'Retry-After': '42' }));
    renderLogin();
    await user.type(await screen.findByLabelText('Email'), 'a@b.co');
    await user.type(screen.getByLabelText('Password'), 'wrong-pass');

    await user.click(screen.getByRole('button', { name: 'Sign in' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Invalid email or password');

    await user.click(screen.getByRole('button', { name: 'Sign in' }));
    expect(await screen.findByText('Too many attempts. Try again in 42 seconds.')).toBeInTheDocument();
  });
});
