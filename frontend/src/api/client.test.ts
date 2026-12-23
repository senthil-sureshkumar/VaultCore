import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError, NetworkError, request, setSessionEndedHandler } from './client';
import { session } from './session';

function json(body: unknown, status = 200, headers: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', ...headers } });
}

const fetchMock = vi.fn<typeof fetch>();

beforeEach(() => {
  vi.stubGlobal('fetch', fetchMock);
  fetchMock.mockReset();
  sessionStorage.clear();
  session.clear();
});

afterEach(() => {
  setSessionEndedHandler(null);
  vi.unstubAllGlobals();
});

describe('request', () => {
  it('sends the access token as a Bearer header', async () => {
    session.set({ accessToken: 'acc-1', refreshToken: 'ref-1' });
    fetchMock.mockResolvedValueOnce(json({ ok: true }));

    await request('/api/me');

    const headers = new Headers(fetchMock.mock.calls[0]![1]!.headers);
    expect(headers.get('Authorization')).toBe('Bearer acc-1');
  });

  it('does not send credentials when auth is off', async () => {
    session.set({ accessToken: 'acc-1', refreshToken: 'ref-1' });
    fetchMock.mockResolvedValueOnce(json({}));

    await request('/api/auth/login', { method: 'POST', body: { a: 1 }, auth: false });

    expect(new Headers(fetchMock.mock.calls[0]![1]!.headers).get('Authorization')).toBeNull();
  });

  it('turns error bodies into ApiError with field errors', async () => {
    fetchMock.mockResolvedValueOnce(
      json({ status: 400, message: 'Validation failed', fieldErrors: { email: 'must be valid' } }, 400),
    );

    await expect(request('/api/x', { auth: false })).rejects.toMatchObject({
      status: 400,
      message: 'Validation failed',
      fieldErrors: { email: 'must be valid' },
    });
  });

  it('exposes Retry-After on 429', async () => {
    fetchMock.mockResolvedValueOnce(json({ message: 'Too many requests' }, 429, { 'Retry-After': '17' }));

    const error = await request('/api/x', { auth: false }).catch((e: unknown) => e);

    expect(error).toBeInstanceOf(ApiError);
    expect((error as ApiError).retryAfterSeconds).toBe(17);
  });

  it('reports an unreachable server as NetworkError', async () => {
    fetchMock.mockRejectedValueOnce(new TypeError('Failed to fetch'));

    await expect(request('/api/x', { auth: false })).rejects.toBeInstanceOf(NetworkError);
  });

  it('copes with non-JSON error pages', async () => {
    fetchMock.mockResolvedValueOnce(new Response('<html>Bad gateway</html>', { status: 502 }));

    await expect(request('/api/x', { auth: false })).rejects.toMatchObject({ status: 502 });
  });
});

describe('automatic refresh', () => {
  it('refreshes once on 401 and replays the request with the new token', async () => {
    session.set({ accessToken: 'old', refreshToken: 'ref-1' });
    fetchMock
      .mockResolvedValueOnce(json({ message: 'expired' }, 401))
      .mockResolvedValueOnce(json({ accessToken: 'new', refreshToken: 'ref-2', tokenType: 'Bearer', expiresInSeconds: 900 }))
      .mockResolvedValueOnce(json({ id: 'u1' }));

    const result = await request<{ id: string }>('/api/me');

    expect(result.id).toBe('u1');
    expect(fetchMock).toHaveBeenCalledTimes(3);
    expect(new Headers(fetchMock.mock.calls[2]![1]!.headers).get('Authorization')).toBe('Bearer new');
    expect(session.refreshToken).toBe('ref-2');
  });

  it('shares ONE refresh between parallel requests (the server rotates tokens, so two would look like theft)', async () => {
    session.set({ accessToken: 'old', refreshToken: 'ref-1' });
    let refreshCalls = 0;
    fetchMock.mockImplementation(async (input, init) => {
      const url = String(input);
      if (url === '/api/auth/refresh') {
        refreshCalls++;
        await new Promise((r) => setTimeout(r, 10));
        return json({ accessToken: 'new', refreshToken: 'ref-2', tokenType: 'Bearer', expiresInSeconds: 900 });
      }
      const bearer = new Headers(init?.headers).get('Authorization');
      return bearer === 'Bearer new' ? json({ ok: true }) : json({ message: 'expired' }, 401);
    });

    await Promise.all([request('/api/a'), request('/api/b'), request('/api/c')]);

    expect(refreshCalls).toBe(1);
  });

  it('ends the session when the refresh token is rejected', async () => {
    session.set({ accessToken: 'old', refreshToken: 'dead' });
    const ended = vi.fn();
    setSessionEndedHandler(ended);
    fetchMock
      .mockResolvedValueOnce(json({ message: 'expired' }, 401))
      .mockResolvedValueOnce(json({ message: 'Invalid refresh token' }, 401));

    await expect(request('/api/me')).rejects.toMatchObject({ status: 401 });

    expect(ended).toHaveBeenCalledTimes(1);
    expect(session.accessToken).toBeNull();
    expect(session.refreshToken).toBeNull();
  });

  it('keeps the session when the refresh fails only because we are offline', async () => {
    session.set({ accessToken: 'old', refreshToken: 'ref-1' });
    const ended = vi.fn();
    setSessionEndedHandler(ended);
    fetchMock.mockResolvedValueOnce(json({ message: 'expired' }, 401)).mockRejectedValueOnce(new TypeError('offline'));

    await expect(request('/api/me')).rejects.toMatchObject({ status: 401 });

    expect(ended).not.toHaveBeenCalled();
    expect(session.refreshToken).toBe('ref-1');
  });

  it('does not loop: a replayed request that is 401 again just fails', async () => {
    session.set({ accessToken: 'old', refreshToken: 'ref-1' });
    fetchMock
      .mockResolvedValueOnce(json({ message: 'expired' }, 401))
      .mockResolvedValueOnce(json({ accessToken: 'new', refreshToken: 'ref-2', tokenType: 'Bearer', expiresInSeconds: 900 }))
      .mockResolvedValueOnce(json({ message: 'still no' }, 401));

    await expect(request('/api/me')).rejects.toMatchObject({ status: 401 });
    expect(fetchMock).toHaveBeenCalledTimes(3);
  });
});
