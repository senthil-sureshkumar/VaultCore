import { useMemo, useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { accountsApi } from '../api/endpoints';
import type { Account } from '../api/types';
import { ChevronRight, ErrorNote, Empty, RowsSkeleton } from '../components/ui';
import { useDocumentTitle } from '../hooks/useDocumentTitle';
import { useFetch } from '../hooks/useFetch';
import { formatAccountNumber } from '../lib/accountNumber';
import { CURRENCIES, formatMoney, type Currency } from '../lib/money';

const CURRENCY_SYMBOL: Record<Currency, string> = { INR: '₹', USD: '$', EUR: '€' };

function totalsByCurrency(accounts: Account[]): Array<[Currency, number]> {
  // Balances in different currencies are never added together: that would be meaningless.
  const totals = new Map<Currency, number>();
  for (const a of accounts) {
    totals.set(a.currency, (totals.get(a.currency) ?? 0) + a.balanceMinor);
  }
  return [...totals.entries()];
}

export function DashboardPage() {
  useDocumentTitle('Your accounts');
  const { data, error, loading, reload } = useFetch((signal) => accountsApi.list(signal), []);
  const totals = useMemo(() => totalsByCurrency(data ?? []), [data]);

  return (
    <>
      <h1>Your accounts</h1>

      {loading && !data && <RowsSkeleton label="Loading your accounts" rows={2} />}
      {error != null && !data && <ErrorNote error={error} onRetry={reload} />}

      {data && (
        <>
          {data.length > 0 && (
            <section className="vault-panel" aria-label="Total balances">
              <p className="vault-panel-label">Total across your accounts</p>
              <ul className="vault-totals">
                {totals.map(([currency, minor]) => (
                  <li key={currency}>
                    <span className="vault-total-amount">{formatMoney(minor, currency)}</span>
                    <span className="vault-total-currency">{currency}</span>
                  </li>
                ))}
              </ul>
            </section>
          )}

          {data.length === 0 ? (
            <Empty title="You have no accounts yet">Choose a currency below to open your first account. It starts at zero.</Empty>
          ) : (
            <ul className="ledger" aria-label="Accounts">
              {data.map((a) => (
                <li key={a.id}>
                  <Link to={`/accounts/${a.id}`} className="ledger-row">
                    <span className="currency-chip" aria-hidden="true">
                      {CURRENCY_SYMBOL[a.currency]}
                    </span>
                    <span className="ledger-main">
                      <span className="ledger-title">{a.currency} account</span>
                      <span className="ledger-sub">{formatAccountNumber(a.accountNumber)}</span>
                    </span>
                    {a.status !== 'ACTIVE' && <span className="badge badge-warn">{a.status.toLowerCase()}</span>}
                    <span className="ledger-amount">{formatMoney(a.balanceMinor, a.currency)}</span>
                    <ChevronRight />
                  </Link>
                </li>
              ))}
            </ul>
          )}

          <OpenAccount onOpened={reload} first={data.length === 0} />
        </>
      )}
    </>
  );
}

function OpenAccount({ onOpened, first }: { onOpened: () => void; first: boolean }) {
  const [currency, setCurrency] = useState<Currency>('INR');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);

  async function open(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    setError(null);
    try {
      await accountsApi.create(currency);
      onOpened();
    } catch (e) {
      setError(e);
    } finally {
      setBusy(false);
    }
  }

  return (
    <form className="inline-form" onSubmit={open}>
      <h2>{first ? 'Open an account' : 'Open another account'}</h2>
      <div className="inline-form-row">
        <label htmlFor="new-currency" className="sr-only">
          Currency
        </label>
        <select id="new-currency" value={currency} onChange={(e) => setCurrency(e.target.value as Currency)}>
          {CURRENCIES.map((c) => (
            <option key={c} value={c}>
              {c}
            </option>
          ))}
        </select>
        <button type="submit" className="button" disabled={busy}>
          {busy ? 'Opening…' : `Open ${currency} account`}
        </button>
      </div>
      <ErrorNote error={error} />
    </form>
  );
}
