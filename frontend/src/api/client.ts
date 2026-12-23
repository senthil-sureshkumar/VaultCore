import type { ApiErrorBody, TokenResponse } from './types';
import { session } from './session';

export class ApiError extends Error {
  constructor(
    public readonly status: number,
    message: string,
    public readonly fieldErrors?: Record<string, string>,
    public readonly retryAfterSeconds?: number,
  ) {
    super(message);
    this.name = 'ApiError';
  }
}

/** The request never got an answer: offline, server down, connection dropped mid-flight. */
export class NetworkError extends Error {
  constructor() {
    super("Can't reach VaultCore. Check your connection and try again.");
    this.name = 'NetworkError';
  }
}

interface RequestOptions {
  method?: string;
  body?: unknown;
  headers?: Record<string, string>;
  /** false for login/register/refresh: no Authorization header and no automatic refresh. */
  auth?: boolean;
  signal?: AbortSignal;
}

export interface RawResponse<T> {
  data: T;
  status: number;
}

let onSessionEnded: (() => void) | null = null;

/** The auth layer registers this so a dead session sends the user back to the login page. */
export function setSessionEndedHandler(handler: (() => void) | null): void {
  onSessionEnded = handler;
}

export async function requestRaw<T>(path: string, options: RequestOptions = {}): Promise<RawResponse<T>> {
  return send<T>(path, options, true);
}

export async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
  return (await send<T>(path, options, true)).data;
}

async function send<T>(path: string, options: RequestOptions, mayRefresh: boolean): Promise<RawResponse<T>> {
  const { method = 'GET', body, headers = {}, auth = true, signal } = options;
  const requestHeaders = new Headers(headers);
  requestHeaders.set('Accept', 'application/json');
  if (body !== undefined) {
    requestHeaders.set('Content-Type', 'application/json');
  }
  if (auth && session.accessToken) {
    requestHeaders.set('Authorization', `Bearer ${session.accessToken}`);
  }

  let response: Response;
  try {
    response = await fetch(path, {
      method,
      headers: requestHeaders,
      body: body === undefined ? undefined : JSON.stringify(body),
      signal,
    });
  } catch (error) {
    if (signal?.aborted) {
      throw error;
    }
    throw new NetworkError();
  }

  // An expired access token is normal (they last 15 minutes): get a new one and replay the request once.
  if (response.status === 401 && auth && mayRefresh && session.refreshToken) {
    if (await refreshAccessToken()) {
      return send<T>(path, options, false);
    }
  }

  if (response.ok) {
    const data = response.status === 204 ? (undefined as T) : ((await response.json()) as T);
    return { data, status: response.status };
  }
  throw await toApiError(response);
}

let refreshInFlight: Promise<boolean> | null = null;

/**
 * Exchanges the refresh token for a new pair. SINGLE FLIGHT: if five requests all hit an expired token at
 * once they share ONE refresh call. The server rotates refresh tokens (each works once), so a second
 * parallel refresh would look like a stolen token being replayed and log the user out everywhere.
 */
export function refreshAccessToken(): Promise<boolean> {
  if (!refreshInFlight) {
    refreshInFlight = doRefresh().finally(() => {
      refreshInFlight = null;
    });
  }
  return refreshInFlight;
}

async function doRefresh(): Promise<boolean> {
  const refreshToken = session.refreshToken;
  if (!refreshToken) {
    return false;
  }
  try {
    const response = await fetch('/api/auth/refresh', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
      body: JSON.stringify({ refreshToken }),
    });
    if (response.ok) {
      session.set((await response.json()) as TokenResponse);
      return true;
    }
    if (response.status === 401) {
      // Expired, revoked or reused: this session is over.
      session.clear();
      onSessionEnded?.();
    }
    return false;
  } catch {
    // Offline: keep the session, the caller reports the original failure and the user can retry.
    return false;
  }
}

async function toApiError(response: Response): Promise<ApiError> {
  let body: Partial<ApiErrorBody> = {};
  try {
    body = (await response.json()) as Partial<ApiErrorBody>;
  } catch {
    // Not JSON (e.g. a proxy error page): fall back to a generic message below.
  }
  const retryAfter = Number(response.headers.get('Retry-After'));
  return new ApiError(
    response.status,
    body.message ?? 'Something went wrong. Try again.',
    body.fieldErrors,
    Number.isFinite(retryAfter) && retryAfter > 0 ? retryAfter : undefined,
  );
}
