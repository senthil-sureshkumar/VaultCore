# VaultCore web app

React 19 + TypeScript + Vite. It talks to the Spring Boot API through `/api/*`.

## Run it

From the repo root (starts Postgres, Redis, the API and this app):

```powershell
powershell -ExecutionPolicy Bypass -File scripts\dev.ps1
```

Or just the frontend, with the API already running on port 8080:

```powershell
npm install
npm run dev
```

Open http://localhost:5173. In development Vite forwards `/api/*` to `localhost:8080`, so the browser sees one
origin and the backend needs no CORS setup.

## Commands

| Command | What it does |
|---|---|
| `npm run dev` | dev server with hot reload |
| `npm test` | unit and component tests (Vitest, Testing Library) |
| `npm run typecheck` | TypeScript check |
| `npm run build` | type check, then a production build in `dist/` |

## Where things are

- `src/api/client.ts`: `fetch` wrapper. Adds the Bearer token, refreshes it once on a 401 (one shared refresh
  for parallel requests), turns error bodies into `ApiError`.
- `src/api/session.ts`: access token in memory, refresh token in `sessionStorage` (and why).
- `src/lib/money.ts`: amounts are parsed from text to integer minor units with string maths, never floats.
- `src/pages/SendPage.tsx`: one `Idempotency-Key` per intended transfer, reused on retry.
- `src/pages/*`: one file per screen (sign in/register, accounts, account history, send money, admin).

## Decisions worth knowing

- **Refresh token in `sessionStorage`.** It survives a reload but not closing the tab, and each tab has its
  own, so two tabs cannot rotate the same token and trip the server's reuse detection. The stronger option is an
  HttpOnly cookie set by the server, which is a backend change.
- **Balances in different currencies are never added together.** The dashboard shows one total per currency.
- **The UI repeats the server's rules** (same currency, enough balance, valid amount) only to save a round trip.
  The server remains the authority.
