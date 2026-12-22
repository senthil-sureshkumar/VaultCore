# Phase 4 spec: `POST /api/transfers`

You write `TransferService.transfer(...)`. This is the contract the tests check.

## Request
```
POST /api/transfers
Authorization: Bearer <access token>
Idempotency-Key: <1-100 chars, chosen by the client>
{ "fromAccountId": "...", "toAccountId": "...", "amountMinor": 30000 }
```
The controller already validates the header and the body shape (400 on bad input).

## Responses
| Situation | Status |
|---|---|
| Money moved by this call | **201** + transfer |
| Same key, same request, seen before | **200** + the ORIGINAL transfer (`replayed = true`), nothing moves |
| Source account missing, not owned by caller, or a system account | **404** `Account not found` |
| Destination account missing | **404** `Account not found` |
| Destination is a system account | **422** |
| Source equals destination | **422** |
| Either account not `ACTIVE` | **422** |
| Currencies differ | **422** |
| Insufficient funds | **422** |
| Same key, DIFFERENT request (other amount or account) | **422** |

Never 500 for any of the above.

## Rules
1. **Ownership:** the caller must own the source account. They may send to anyone's normal account.
2. **Double-entry:** exactly two ledger entries per transfer, same `transfer_id`, same amount: a DEBIT on the source and a CREDIT on the destination. Cached balances change by the same amounts.
3. **Atomic:** transfer row + both ledger entries + both balance changes commit together or not at all.
4. **No overdraft, ever:** a balance can reach exactly 0 but never below, even under parallel requests.
5. **Idempotency scope:** the key is per user (`UNIQUE (initiated_by, idempotency_key)` already exists in the DB). Two users may use the same key string independently.
6. **Same-request check:** `transfers.request_hash` must let you tell "same request again" from "same key, different request". Hash the meaningful fields (from, to, amount).
7. **Failures do not consume the key:** a rejected attempt (e.g. insufficient funds) stores nothing, so the client can fix the problem and retry with the same key.
8. **Concurrent duplicates:** if 10 identical requests (same key) arrive at once, money moves **once**. The others must get 200 (the original result) or 409 (in progress, try again). Never a second movement, never a 500.
9. **No deadlocks:** A to B and B to A at the same time must both finish.

## Edge cases to think about before you code
- What exactly stops two threads both reading balance = 100 and both spending 100?
- What if two requests lock the same two accounts in opposite order?
- Two requests with the same key arrive in the same millisecond. Who wins, and how does the loser find out?
- A replayed request arrives after the source account was frozen. What do you return? (Tests expect the original result: the replay check comes first.)
- `@Transactional` only rolls back on RuntimeException by default. Which of your exceptions are runtime exceptions?
- If you catch an exception inside a `@Transactional` method, is the transaction still usable? (Postgres marks it aborted after a SQL error.)

## Done means
`mvn test` is fully green, including `TransferIntegrationTest` and `TransferConcurrencyTest`, with no 5xx anywhere.
