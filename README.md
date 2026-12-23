# VaultCore

A digital banking backend with a web app: customers hold accounts in INR, USD or EUR and send money to each
other. Every transfer is recorded twice in a double-entry ledger, happens exactly once however often a client
retries, and cannot overdraw an account however many requests arrive at the same moment.

**Stack:** Java 21, Spring Boot 3.5, Spring Security (JWT), Spring Data JPA, PostgreSQL 16, Flyway, Redis 7,
Docker Compose, JUnit 5 and Testcontainers. The web app is React 19 + TypeScript + Vite
(see [frontend/README.md](frontend/README.md)).

## Screenshots

| | |
|---|---|
| ![Sign in](docs/screenshots/01-sign-in.jpg) | ![Accounts, one total per currency](docs/screenshots/02-accounts.jpg) |
| **Sign in.** | **Accounts.** One total per currency, never added together. |
| ![Account history](docs/screenshots/03-account-history.jpg) | ![Send money](docs/screenshots/04-send-money.jpg) |
| **Account history.** Newest first, paginated, with the counterparty. | **Send money.** Look up the recipient by account number; amounts are checked before anything is sent. |
| ![Review before sending](docs/screenshots/05-review-transfer.jpg) | ![Money sent](docs/screenshots/06-money-sent.jpg) |
| **Review.** Nothing moves until you confirm. | **Sent.** The dial clicks shut. A retry after a dropped connection reuses the same Idempotency-Key. |
| ![Admin: reconciliation and audit log](docs/screenshots/07-admin-reconciliation-audit.jpg) | ![Swagger UI](docs/screenshots/08-api-docs.jpg) |
| **Admin.** Reconciliation check and the filterable audit log. | **API docs.** Swagger UI at `/swagger-ui.html`. |

The screenshots show demo data from a local development database.

## Run it

You need Docker Desktop, JDK 21 and Node 20.19 or newer.

```powershell
powershell -ExecutionPolicy Bypass -File scripts\dev.ps1
```

That starts Postgres and Redis, the API on http://localhost:8080 and the web app on http://localhost:5173.
It also creates a **dev-only** admin so you can try deposits (the sign-in is printed by the script; change it with
`ADMIN_EMAIL` / `ADMIN_PASSWORD`).

| What | Where |
|---|---|
| Web app | http://localhost:5173 |
| API | http://localhost:8080 |
| API docs (Swagger UI) | http://localhost:8080/swagger-ui.html |
| OpenAPI spec | http://localhost:8080/v3/api-docs |

If Docker Desktop will not start (stale socket files after a crash), run `scripts\start-docker.ps1`.

### Tests

```powershell
mvn test
```

Needs Docker running: the integration tests start real Postgres and Redis with Testcontainers, so what is tested
is what runs. The frontend has its own tests: `cd frontend; npm test`.

## What it does

| Area | Endpoints |
|---|---|
| Authentication | `POST /api/auth/register`, `login`, `refresh`, `logout`, and `GET /api/me` |
| Accounts | `POST /api/accounts`, `GET /api/accounts`, `GET /api/accounts/{id}`, `GET /api/accounts/lookup?accountNumber=` |
| History | `GET /api/accounts/{id}/transactions?page=&size=` (newest first) |
| Transfers | `POST /api/transfers` with a required `Idempotency-Key` header |
| Admin | `POST /api/admin/accounts/{id}/deposit`, `GET /api/admin/reconciliation`, `GET /api/admin/audit-log` |
| Health | `GET /api/health` (checks Postgres and Redis) |

Amounts are integers in minor units (`25000` is 250.00). Every error has one shape,
`{status, error, message, timestamp, fieldErrors?}`, and stack traces are never returned.

## How it works, and why

### Money is an integer, and the ledger is the truth
Amounts are `BIGINT` minor units, so there is no rounding anywhere. Each transfer writes one DEBIT and one
CREDIT entry (equal amounts) in the same database transaction as the balance updates. `ledger_entries` is
append-only: a Postgres trigger rejects `UPDATE` and `DELETE`, so history cannot be rewritten even by a bug.

`accounts.cached_balance` exists for speed, and the ledger is the truth. `GET /api/admin/reconciliation`
recomputes every balance from the entries and lists any account that disagrees, plus any transfer whose debits
and credits differ. Customer accounts also have `CHECK (cached_balance >= 0)` in the database, a last line of
defence if application code ever gets it wrong (the bank's own accounts are exempt, since they fund deposits).

### Exactly-once transfers (idempotency)
The client sends an `Idempotency-Key`. `UNIQUE (initiated_by, idempotency_key)` makes the database the referee:

- Same key, same request: the original transfer is returned with `200`, and no money moves.
- Same key, different request: `422`, because it is almost certainly a client bug.
- Two identical requests at the same instant: one wins; the other gets `200` or `409` ("in progress, retry").
- Failed transfers (for example, insufficient funds) do not consume the key.

### No double-spend, no deadlock
A transfer locks both account rows with `SELECT ... FOR UPDATE`, always **lower id first**. If two transfers
could take their locks in opposite orders (A to B while B to A), each would hold what the other waits for and
Postgres would have to kill one. A single global order makes that impossible. Balance checks happen only after
the locks are held.

*Why pessimistic locking and not optimistic retries?* Bank accounts see real contention, so waiting briefly in
line is cheaper and simpler than failing and retrying, and the code stays easy to reason about.

The test suite proves this rather than assuming it:
[FiftyParallelTransfersTest](src/test/java/com/vaultcore/transfer/FiftyParallelTransfersTest.java) fires 50 requests
at the same instant. Five accounts pay each other in every direction and every final balance is checked to the
paisa. 50 spends race against a balance that affords exactly 33 and exactly 33 succeed. 25 requests are sent twice
with the same key and exactly 25 transfers happen. We also broke the code on purpose to check the tests can fail:
dropping the lock ordering produced 27 Postgres deadlocks, and removing the locks tripped the balance constraint.

### Authentication
Passwords use BCrypt. Access tokens are short-lived (15 minutes) JWTs, signed HS256 and checked for the algorithm.
Refresh tokens are random, stored only as a SHA-256 hash, and **rotated** on every use. If an old one is replayed,
all of that user's sessions are revoked. Login gives the same answer for an unknown email and a wrong password,
and spends the same time on both.

Customers can only touch their own accounts. Someone else's account returns `404`, not `403`, so ids cannot be
probed. Admin routes need the `ADMIN` role, which no API call can grant: the first admin is created at startup
from `ADMIN_EMAIL` / `ADMIN_PASSWORD`.

### Rate limiting
Redis counters, incremented and expired by one atomic Lua script. Defaults per minute: 10 logins per IP, 5 per
email, 20 transfers per user, 30 account lookups per user. Over the limit gives `429` with `Retry-After`. If Redis
is down the limiter fails open (and logs it), because a cache outage should not stop all banking.

### Audit log
Append-only (also trigger-protected). Records registrations, logins and failures, token reuse, account creation,
deposits, completed transfers and rate-limit hits. Audit rows join the caller's transaction, so a transfer that
rolls back leaves no audit row, while a failed login still gets one. Passwords and tokens are never logged.

## Project layout

```
src/main/java/com/vaultcore/
  account/    accounts, lookup by number
  audit/      audit log writes and admin read endpoint
  auth/       register, login, JWT, refresh rotation, security rules
  common/     error handling, config, paging
  health/     health check
  ledger/     ledger entries, deposits, history, reconciliation
  ratelimit/  Redis limiter and servlet filter
  transfer/   transfers: idempotency and locking
  user/       users and roles
src/main/resources/db/migration/   Flyway V1 to V6 (the schema, constraints and triggers)
frontend/                          React app
scripts/                           dev.ps1 and start-docker.ps1
docs/                              design notes
```

## Configuration

| Variable | Default | Meaning |
|---|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | local compose values | PostgreSQL |
| `REDIS_HOST`, `REDIS_PORT` | `localhost`, `6379` | Redis |
| `JWT_SECRET` | dev value | **Set this anywhere real.** The app refuses secrets under 32 bytes |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | unset | If both set, creates an admin at startup |
| `API_DOCS_ENABLED` | `true` | Set `false` in production to turn off Swagger UI and `/v3/api-docs` |
| `POSTGRES_PORT`, `REDIS_PORT` | `5432`, `6379` | Host ports for docker compose, if those are taken |

Rate limits are under `vaultcore.rate-limit.*` in `application.yml`.

## Known limits and shortcuts

These are deliberate and worth knowing before you rely on this for anything real:

- **Admin deposits are not idempotent** and do not lock. They only add to a customer balance, so they cannot
  overdraw, but a retried deposit credits twice.
- **Rate limits use a fixed window.** A client can briefly send up to double the limit across a window boundary.
  The per-email login limit also lets an attacker lock a victim out for a minute.
- **The client IP is the TCP peer address.** `X-Forwarded-For` is ignored because any client can fake it; behind a
  reverse proxy you would configure trusted proxies.
- **A disabled user keeps a valid access token for up to 15 minutes.** Refresh does check the user.
- **The web app keeps the refresh token in `sessionStorage`.** An HttpOnly cookie would be safer.
- **Not built:** email verification, password reset, account freezing or closing endpoints, currency conversion.
- **Defaults are for development.** The dev JWT secret and database passwords must be replaced in production.
