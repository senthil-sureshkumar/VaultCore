import { request, requestRaw } from './client';
import { session } from './session';
import type {
  Account,
  AccountLookup,
  AuditLogEntry,
  DepositResult,
  Page,
  ReconciliationReport,
  TokenResponse,
  Transaction,
  Transfer,
  TransferOutcome,
  TransferRequest,
  User,
} from './types';
import type { Currency } from '../lib/money';

export const authApi = {
  register: (email: string, password: string) =>
    request<User>('/api/auth/register', { method: 'POST', body: { email, password }, auth: false }),

  async login(email: string, password: string): Promise<void> {
    const tokens = await request<TokenResponse>('/api/auth/login', {
      method: 'POST',
      body: { email, password },
      auth: false,
    });
    session.set(tokens);
  },

  async logout(): Promise<void> {
    const refreshToken = session.refreshToken;
    if (refreshToken) {
      // Best effort: even if the server is unreachable the user is signed out locally.
      await request<void>('/api/auth/logout', { method: 'POST', body: { refreshToken }, auth: false }).catch(
        () => undefined,
      );
    }
  },

  me: (signal?: AbortSignal) => request<User>('/api/me', { signal }),
};

export const accountsApi = {
  list: (signal?: AbortSignal) => request<Account[]>('/api/accounts', { signal }),

  create: (currency: Currency) => request<Account>('/api/accounts', { method: 'POST', body: { currency } }),

  lookup: (accountNumber: string, signal?: AbortSignal) =>
    request<AccountLookup>(`/api/accounts/lookup?accountNumber=${encodeURIComponent(accountNumber)}`, { signal }),

  history: (accountId: string, page: number, size: number, signal?: AbortSignal) =>
    request<Page<Transaction>>(`/api/accounts/${accountId}/transactions?page=${page}&size=${size}`, { signal }),
};

export const transfersApi = {
  /**
   * The Idempotency-Key makes this safe to retry: the server stores the result under the key, so sending the
   * same key again returns the original transfer (HTTP 200) instead of moving the money a second time.
   */
  async create(idempotencyKey: string, body: TransferRequest): Promise<TransferOutcome> {
    const { data, status } = await requestRaw<Transfer>('/api/transfers', {
      method: 'POST',
      body,
      headers: { 'Idempotency-Key': idempotencyKey },
    });
    return { transfer: data, replayed: status === 200 };
  },
};

export const adminApi = {
  deposit: (accountId: string, amountMinor: number) =>
    request<DepositResult>(`/api/admin/accounts/${accountId}/deposit`, { method: 'POST', body: { amountMinor } }),

  reconciliation: (signal?: AbortSignal) => request<ReconciliationReport>('/api/admin/reconciliation', { signal }),

  auditLog: (action: string, page: number, size: number, signal?: AbortSignal) => {
    const query = new URLSearchParams({ page: String(page), size: String(size) });
    if (action) {
      query.set('action', action);
    }
    return request<Page<AuditLogEntry>>(`/api/admin/audit-log?${query.toString()}`, { signal });
  },
};
