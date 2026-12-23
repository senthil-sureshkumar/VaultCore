/**
 * Where the tokens live, and why:
 *  - The ACCESS token (15 minutes) is only kept in memory: it is gone on reload and cannot be read
 *    from storage by a malicious script.
 *  - The REFRESH token goes in sessionStorage so a page reload does not log you out. It is per tab
 *    and disappears when the tab closes. (localStorage would be shared between tabs, and two tabs
 *    rotating the same refresh token would trip the server's reuse detection and log you out.)
 * Tradeoff: any script running on the page could still read sessionStorage (XSS). The strongest fix is an
 * HttpOnly cookie set by the server, which would be a backend change.
 */
const REFRESH_KEY = 'vaultcore.refresh';

let accessToken: string | null = null;

function readRefresh(): string | null {
  try {
    return sessionStorage.getItem(REFRESH_KEY);
  } catch {
    return null;
  }
}

export const session = {
  get accessToken(): string | null {
    return accessToken;
  },
  get refreshToken(): string | null {
    return readRefresh();
  },
  set(tokens: { accessToken: string; refreshToken: string }): void {
    accessToken = tokens.accessToken;
    try {
      sessionStorage.setItem(REFRESH_KEY, tokens.refreshToken);
    } catch {
      // Storage blocked (private mode): the session simply will not survive a reload.
    }
  },
  clear(): void {
    accessToken = null;
    try {
      sessionStorage.removeItem(REFRESH_KEY);
    } catch {
      // nothing to clean up
    }
  },
};
