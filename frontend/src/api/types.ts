import type { Currency } from '../lib/money';

export type Role = 'CUSTOMER' | 'ADMIN';
export type AccountStatus = 'ACTIVE' | 'FROZEN' | 'CLOSED';

export interface User {
  id: string;
  email: string;
  role: Role;
}

export interface TokenResponse {
  accessToken: string;
  refreshToken: string;
  tokenType: string;
  expiresInSeconds: number;
}

export interface Account {
  id: string;
  accountNumber: string;
  currency: Currency;
  status: AccountStatus;
  balanceMinor: number;
}

export interface AccountLookup {
  id: string;
  accountNumber: string;
  currency: Currency;
  status: AccountStatus;
}

export interface Transaction {
  id: number;
  transferId: string;
  direction: 'DEBIT' | 'CREDIT';
  amountMinor: number;
  currency: Currency;
  counterpartyAccountNumber: string;
  createdAt: string;
}

export interface Page<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface Transfer {
  id: string;
  fromAccountId: string;
  toAccountId: string;
  amountMinor: number;
  currency: Currency;
  status: 'COMPLETED' | 'FAILED';
  createdAt: string;
}

/** replayed = the server already had this Idempotency-Key and returned the original transfer. */
export interface TransferOutcome {
  transfer: Transfer;
  replayed: boolean;
}

export interface TransferRequest {
  fromAccountId: string;
  toAccountId: string;
  amountMinor: number;
}

export interface DepositResult {
  transferId: string;
  accountId: string;
  amountMinor: number;
  balanceMinor: number;
}

export interface BalanceMismatch {
  accountId: string;
  cachedBalance: number;
  derivedBalance: number;
}

export interface ReconciliationReport {
  healthy: boolean;
  balanceMismatches: BalanceMismatch[];
  unbalancedTransfers: string[];
}

export interface AuditLogEntry {
  id: number;
  actorUserId: string | null;
  action: string;
  entityType: string | null;
  entityId: string | null;
  details: Record<string, unknown> | null;
  ipAddress: string | null;
  createdAt: string;
}

export interface ApiErrorBody {
  status: number;
  error: string;
  message: string;
  fieldErrors?: Record<string, string>;
}
