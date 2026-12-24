import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ApiError } from '../api/client';
import { accountsApi } from '../api/endpoints';
import { Empty, ErrorNote, Note, RowsSkeleton, Spinner } from '../components/ui';
import { useDocumentTitle } from '../hooks/useDocumentTitle';
import { useFetch } from '../hooks/useFetch';
import { formatAccountNumber, isSystemAccountNumber } from '../lib/accountNumber';
import { formatWhen } from '../lib/dates';
import { FormProblem } from '../lib/errors';
import { formatMoney } from '../lib/money';

const PAGE_SIZE = 10;

export function AccountPage() {
  useDocumentTitle('Account');
  const { id = '' } = useParams();
  const [page, setPage] = useState(0);

  // There is no "get one account" list call that is cheaper than this: the list is tiny and the server
  // already filters it to the caller, so an unknown or foreign id simply is not in it.
  const accounts = useFetch((signal) => accountsApi.list(signal), []);
  const history = useFetch((signal) => accountsApi.history(id, page, PAGE_SIZE, signal), [id, page]);
  const account = accounts.data?.find((a) => a.id === id);

  if (accounts.loading && !accounts.data) return <Spinner label="Loading account" />;
  if (accounts.data && !account) {
    return (
      <Empty title="Account not found">
        <Link to="/">Back to your accounts</Link>
      </Empty>
    );
  }
  if (accounts.error != null) return <ErrorNote error={accounts.error} onRetry={accounts.reload} />;
  if (!account) return null;

  const pageData = history.data;
  return (
    <>
      <p className="crumbs">
        <Link to="/">Accounts</Link>
      </p>
      <header className="account-head">
        <div>
          <h1>{account.currency} account</h1>
          <p className="account-number">{formatAccountNumber(account.accountNumber)}</p>
        </div>
        <div className="account-balance">
          <span className="account-balance-label">Balance</span>
          <span className="account-balance-amount">{formatMoney(account.balanceMinor, account.currency)}</span>
        </div>
      </header>

      {account.status === 'ACTIVE' ? (
        <Link to={`/send?from=${account.id}`} className="button button-primary">
          Send money
        </Link>
      ) : (
        <Note tone="warn">This account is {account.status.toLowerCase()}, so it can't send or receive money.</Note>
      )}

      <h2>Transactions</h2>
      {history.loading && !pageData && <RowsSkeleton label="Loading transactions" rows={4} />}
      {history.error != null && !pageData && (
        <ErrorNote
          error={history.error instanceof ApiError && history.error.status === 404 ? new FormProblem('Account not found') : history.error}
          onRetry={history.reload}
        />
      )}
      {pageData && pageData.content.length === 0 && (
        <Empty title="No transactions yet">Money you send or receive will show up here.</Empty>
      )}
      {pageData && pageData.content.length > 0 && (
        <>
          <ul className="ledger" aria-label="Transactions" aria-busy={history.loading}>
            {pageData.content.map((t) => {
              const credit = t.direction === 'CREDIT';
              const bank = isSystemAccountNumber(t.counterpartyAccountNumber);
              return (
                <li key={t.id} className="ledger-row ledger-row-static">
                  <span className="ledger-main">
                    <span className="ledger-title">
                      {credit ? 'Received from ' : 'Sent to '}
                      {bank ? 'VaultCore' : formatAccountNumber(t.counterpartyAccountNumber)}
                    </span>
                    <span className="ledger-sub">{formatWhen(t.createdAt)}</span>
                  </span>
                  <span className={`ledger-amount ${credit ? 'amount-credit' : 'amount-debit'}`}>
                    <span className="sr-only">{credit ? 'plus ' : 'minus '}</span>
                    {credit ? '+' : '−'}
                    {formatMoney(t.amountMinor, t.currency)}
                  </span>
                </li>
              );
            })}
          </ul>

          {pageData.totalPages > 1 && (
          <nav className="pager" aria-label="Transaction pages">
            <button type="button" className="button button-quiet" disabled={page === 0 || history.loading} onClick={() => setPage(page - 1)}>
              Newer
            </button>
            <span className="pager-status">
              Page {pageData.page + 1} of {Math.max(pageData.totalPages, 1)}
            </span>
            <button
              type="button"
              className="button button-quiet"
              disabled={page + 1 >= pageData.totalPages || history.loading}
              onClick={() => setPage(page + 1)}
            >
              Older
            </button>
          </nav>
          )}
        </>
      )}
    </>
  );
}
