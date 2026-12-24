import { useState, type FormEvent } from 'react';
import { ApiError } from '../api/client';
import { accountsApi, adminApi } from '../api/endpoints';
import type { AccountLookup, DepositResult, ReconciliationReport } from '../api/types';
import { Empty, ErrorNote, Field, Note, RowsSkeleton } from '../components/ui';
import { useDocumentTitle } from '../hooks/useDocumentTitle';
import { useFetch } from '../hooks/useFetch';
import { isValidAccountNumber, normalizeAccountNumber } from '../lib/accountNumber';
import { FormProblem } from '../lib/errors';
import { formatWhen } from '../lib/dates';
import { formatMoney, formatPlain, parseAmountToMinor } from '../lib/money';

export function AdminPage() {
  useDocumentTitle('Admin');
  return (
    <>
      <h1>Admin</h1>
      <DepositSection />
      <ReconciliationSection />
      <AuditSection />
    </>
  );
}

function DepositSection() {
  const [numberInput, setNumberInput] = useState('');
  const [amountInput, setAmountInput] = useState('');
  const [target, setTarget] = useState<AccountLookup | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [result, setResult] = useState<DepositResult | null>(null);
  const [busy, setBusy] = useState(false);

  async function submit(event: FormEvent) {
    event.preventDefault();
    setError(null);
    setResult(null);
    const number = normalizeAccountNumber(numberInput);
    const amount = parseAmountToMinor(amountInput);
    if (!isValidAccountNumber(number)) return setError(new FormProblem('Account numbers look like VC 1234 5678 9012.'));
    if (amount === null) return setError(new FormProblem('Enter an amount like 250 or 99.50.'));

    setBusy(true);
    try {
      const account = await accountsApi.lookup(number);
      setTarget(account);
      setResult(await adminApi.deposit(account.id, amount));
      setAmountInput('');
    } catch (e) {
      setError(e instanceof ApiError && e.status === 404 ? new FormProblem('No account has that number.') : e);
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="section">
      <h2>Deposit funds</h2>
      <p className="muted">Adds money from the bank's own account. Each click deposits once, so don't repeat a deposit that succeeded.</p>
      <form onSubmit={submit} noValidate className="stack narrow">
        <Field id="dep-number" label="Account number">
          <input id="dep-number" autoComplete="off" spellCheck={false} value={numberInput} onChange={(e) => setNumberInput(e.target.value)} placeholder="VC 1234 5678 9012" />
        </Field>
        <Field id="dep-amount" label="Amount in the account's currency">
          <input id="dep-amount" inputMode="decimal" autoComplete="off" value={amountInput} onChange={(e) => setAmountInput(e.target.value)} placeholder="0.00" />
        </Field>
        <ErrorNote error={error} />
        {result && target && (
          <Note tone="ok" role="status">
            Deposited {formatMoney(result.amountMinor, target.currency)}. New balance {formatMoney(result.balanceMinor, target.currency)}.
          </Note>
        )}
        <button type="submit" className="button button-primary" disabled={busy}>
          {busy ? 'Depositing…' : 'Deposit'}
        </button>
      </form>
    </section>
  );
}

function ReconciliationSection() {
  const [report, setReport] = useState<ReconciliationReport | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);

  async function run() {
    setBusy(true);
    setError(null);
    try {
      setReport(await adminApi.reconciliation());
    } catch (e) {
      setError(e);
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="section">
      <h2>Reconciliation</h2>
      <p className="muted">Checks that every stored balance equals what the ledger entries add up to.</p>
      <button type="button" className="button" onClick={run} disabled={busy}>
        {busy ? 'Checking…' : 'Run check'}
      </button>
      <ErrorNote error={error} />
      {report && report.healthy && (
        <Note tone="ok" role="status">
          All balances match the ledger, and every transfer has equal debits and credits.
        </Note>
      )}
      {report && !report.healthy && (
        <Note tone="error" role="alert">
          <div>
            <p>
              <strong>The books do not balance.</strong>
            </p>
            {report.balanceMismatches.length > 0 && (
              <ul className="plain-list">
                {report.balanceMismatches.map((m) => (
                  <li key={m.accountId}>
                    Account {m.accountId}: stored {formatPlain(m.cachedBalance)}, ledger says {formatPlain(m.derivedBalance)}
                  </li>
                ))}
              </ul>
            )}
            {report.unbalancedTransfers.length > 0 && (
              <ul className="plain-list">
                {report.unbalancedTransfers.map((id) => (
                  <li key={id}>Transfer {id}: debits and credits differ</li>
                ))}
              </ul>
            )}
          </div>
        </Note>
      )}
    </section>
  );
}

const ACTIONS = [
  'REGISTER',
  'LOGIN_SUCCESS',
  'LOGIN_FAILURE',
  'LOGOUT',
  'TOKEN_REUSE_DETECTED',
  'ACCOUNT_CREATED',
  'DEPOSIT',
  'TRANSFER_COMPLETED',
  'RATE_LIMITED',
];

function AuditSection() {
  const [action, setAction] = useState('');
  const [page, setPage] = useState(0);
  const { data, error, loading, reload } = useFetch((signal) => adminApi.auditLog(action, page, 10, signal), [action, page]);

  return (
    <section className="section">
      <h2>Audit log</h2>
      <div className="inline-form-row">
        <label htmlFor="audit-action" className="sr-only">
          Filter by action
        </label>
        <select
          id="audit-action"
          value={action}
          onChange={(e) => {
            setAction(e.target.value);
            setPage(0);
          }}
        >
          <option value="">All actions</option>
          {ACTIONS.map((a) => (
            <option key={a} value={a}>
              {a.toLowerCase().replace(/_/g, ' ')}
            </option>
          ))}
        </select>
      </div>

      {loading && !data && <RowsSkeleton label="Loading the audit log" rows={4} />}
      {error != null && <ErrorNote error={error} onRetry={reload} />}
      {data && data.content.length === 0 && <Empty title="Nothing recorded for this filter" />}
      {data && data.content.length > 0 && (
        <>
          <ul className="ledger" aria-label="Audit log" aria-busy={loading}>
            {data.content.map((e) => (
              <li key={e.id} className="ledger-row ledger-row-static">
                <span className="ledger-main">
                  <span className="ledger-title">{e.action.toLowerCase().replace(/_/g, ' ')}</span>
                  <span className="ledger-sub">
                    {formatWhen(e.createdAt)}
                    {e.ipAddress ? `, from ${e.ipAddress}` : ''}
                    {e.actorUserId ? '' : ', no signed-in user'}
                  </span>
                  {e.details && <span className="ledger-sub mono">{JSON.stringify(e.details)}</span>}
                </span>
              </li>
            ))}
          </ul>
          {data.totalPages > 1 && (
          <nav className="pager" aria-label="Audit log pages">
            <button type="button" className="button button-quiet" disabled={page === 0 || loading} onClick={() => setPage(page - 1)}>
              Newer
            </button>
            <span className="pager-status">
              Page {data.page + 1} of {Math.max(data.totalPages, 1)}
            </span>
            <button type="button" className="button button-quiet" disabled={page + 1 >= data.totalPages || loading} onClick={() => setPage(page + 1)}>
              Older
            </button>
          </nav>
          )}
        </>
      )}
    </section>
  );
}
