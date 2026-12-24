import { useEffect, useMemo, useRef, useState, type FormEvent } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { ApiError } from '../api/client';
import { accountsApi, transfersApi } from '../api/endpoints';
import type { AccountLookup, TransferOutcome } from '../api/types';
import { Empty, ErrorNote, Field, LockDial, Note, RowsSkeleton } from '../components/ui';
import { useDocumentTitle } from '../hooks/useDocumentTitle';
import { useFetch } from '../hooks/useFetch';
import { formatAccountNumber, isValidAccountNumber, normalizeAccountNumber } from '../lib/accountNumber';
import { describeError, FormProblem, outcomeIsUncertain } from '../lib/errors';
import { formatMoney, parseAmountToMinor } from '../lib/money';

type Step = 'form' | 'review' | 'sending' | 'done';

export function SendPage() {
  useDocumentTitle('Send money');
  const [params] = useSearchParams();
  const accounts = useFetch((signal) => accountsApi.list(signal), []);

  const [fromId, setFromId] = useState(params.get('from') ?? '');
  const [numberInput, setNumberInput] = useState('');
  const [recipient, setRecipient] = useState<AccountLookup | null>(null);
  const [lookupError, setLookupError] = useState<unknown>(null);
  const [looking, setLooking] = useState(false);
  const [amountInput, setAmountInput] = useState('');
  const [step, setStep] = useState<Step>('form');
  const [sendError, setSendError] = useState<unknown>(null);
  const [outcome, setOutcome] = useState<TransferOutcome | null>(null);

  /**
   * One Idempotency-Key per *intended* transfer. It is created on the first attempt and kept for retries, so
   * if the network drops after the server moved the money, pressing "Try again" cannot send it twice: the
   * server recognises the key and returns the original result. It is thrown away once the transfer is done or
   * when the user changes what they are sending (a different transfer needs a different key).
   */
  const keyRef = useRef<{ key: string; fingerprint: string } | null>(null);

  const usable = useMemo(() => (accounts.data ?? []).filter((a) => a.status === 'ACTIVE'), [accounts.data]);
  const from = usable.find((a) => a.id === fromId) ?? null;
  const amountMinor = parseAmountToMinor(amountInput);

  useEffect(() => {
    if (!fromId && usable[0]) setFromId(usable[0].id);
  }, [usable, fromId]);

  function resetAttempt() {
    keyRef.current = null;
    setSendError(null);
  }

  async function findRecipient() {
    const normalized = normalizeAccountNumber(numberInput);
    setRecipient(null);
    setLookupError(null);
    resetAttempt();
    if (!isValidAccountNumber(normalized)) {
      setLookupError(new FormProblem('Account numbers look like VC 1234 5678 9012.'));
      return;
    }
    setLooking(true);
    try {
      setRecipient(await accountsApi.lookup(normalized));
    } catch (e) {
      setLookupError(e instanceof ApiError && e.status === 404 ? new FormProblem('No account has that number.') : e);
    } finally {
      setLooking(false);
    }
  }

  const problem = (() => {
    if (!from) return 'Choose an account to send from.';
    if (!recipient) return 'Find the account you are sending to.';
    if (recipient.id === from.id) return "You can't send money to the same account.";
    if (recipient.status !== 'ACTIVE') return 'That account is not accepting money right now.';
    if (recipient.currency !== from.currency) {
      return `That account holds ${recipient.currency}. Send from a ${recipient.currency} account instead.`;
    }
    if (amountMinor === null) return 'Enter an amount like 250 or 99.50.';
    if (amountMinor > from.balanceMinor) return `You only have ${formatMoney(from.balanceMinor, from.currency)} in this account.`;
    return null;
  })();

  function review(event: FormEvent) {
    event.preventDefault();
    if (!problem) setStep('review');
  }

  async function send() {
    if (!from || !recipient || amountMinor === null) return;
    const fingerprint = `${from.id}|${recipient.id}|${amountMinor}`;
    if (!keyRef.current || keyRef.current.fingerprint !== fingerprint) {
      keyRef.current = { key: crypto.randomUUID(), fingerprint };
    }
    setStep('sending');
    setSendError(null);
    try {
      const result = await transfersApi.create(keyRef.current.key, {
        fromAccountId: from.id,
        toAccountId: recipient.id,
        amountMinor,
      });
      keyRef.current = null;
      setOutcome(result);
      setStep('done');
      accounts.reload();
    } catch (e) {
      setSendError(e);
      setStep('review');
      // A definite "no" (insufficient funds, validation...) will not succeed on retry: start fresh next time.
      if (!outcomeIsUncertain(e)) keyRef.current = null;
    }
  }

  function startOver() {
    setNumberInput('');
    setRecipient(null);
    setAmountInput('');
    setOutcome(null);
    setSendError(null);
    keyRef.current = null;
    setStep('form');
  }

  if (accounts.loading && !accounts.data) return <RowsSkeleton label="Loading your accounts" rows={2} />;
  if (accounts.error != null && !accounts.data) return <ErrorNote error={accounts.error} onRetry={accounts.reload} />;
  if (usable.length === 0) {
    return (
      <>
        <h1>Send money</h1>
        <Empty title="You need an account first">
          <Link to="/">Open an account</Link> to send money.
        </Empty>
      </>
    );
  }

  if (step === 'done' && outcome && from && recipient) {
    return (
      <div className="receipt" role="status">
        <LockDial state="locked" />
        <h1>{outcome.replayed ? 'Already sent' : 'Money sent'}</h1>
        <p className="receipt-amount">{formatMoney(outcome.transfer.amountMinor, outcome.transfer.currency)}</p>
        <p className="lede">
          to {formatAccountNumber(recipient.accountNumber)}
          {outcome.replayed && '. This transfer had already gone through, so it was not repeated.'}
        </p>
        <div className="actions">
          <Link to={`/accounts/${from.id}`} className="button button-primary">
            View transactions
          </Link>
          <button type="button" className="button" onClick={startOver}>
            Send more
          </button>
        </div>
      </div>
    );
  }

  const busy = step === 'sending';

  if (step === 'review' || step === 'sending') {
    return (
      <div className="narrow">
        <h1>Check and send</h1>
        {busy && (
          <div className="sending" role="status">
            <LockDial state="turning" />
            <p>Sending…</p>
          </div>
        )}
        <dl className="summary">
          <div>
            <dt>From</dt>
            <dd>
              {from?.currency} account <span className="muted">{from && formatAccountNumber(from.accountNumber)}</span>
            </dd>
          </div>
          <div>
            <dt>To</dt>
            <dd>{recipient && formatAccountNumber(recipient.accountNumber)}</dd>
          </div>
          <div>
            <dt>Amount</dt>
            <dd className="summary-amount">{from && amountMinor !== null && formatMoney(amountMinor, from.currency)}</dd>
          </div>
        </dl>

        {sendError != null && (
          <Note tone="error" role="alert">
            <span>
              {describeError(sendError)}
              {outcomeIsUncertain(sendError) && ' If the money already left, trying again will not send it twice.'}
            </span>
          </Note>
        )}

        <div className="actions">
          <button type="button" className="button button-primary" onClick={send} disabled={busy}>
            {busy ? 'Sending…' : sendError != null && outcomeIsUncertain(sendError) ? 'Try again' : `Send ${from && amountMinor !== null ? formatMoney(amountMinor, from.currency) : ''}`}
          </button>
          <button type="button" className="button button-quiet" onClick={() => setStep('form')} disabled={busy}>
            Edit details
          </button>
        </div>
      </div>
    );
  }

  return (
    <div className="narrow">
      <h1>Send money</h1>
      <form onSubmit={review} noValidate className="stack">
        <Field id="from" label="From">
          <select
            id="from"
            value={fromId}
            onChange={(e) => {
              setFromId(e.target.value);
              resetAttempt();
            }}
          >
            {usable.map((a) => (
              <option key={a.id} value={a.id}>
                {a.currency} account, {formatMoney(a.balanceMinor, a.currency)}
              </option>
            ))}
          </select>
        </Field>

        <Field id="to" label="To account number" hint="Ask the person for their number. It starts with VC.">
          <div className="input-with-button">
            <input
              id="to"
              inputMode="text"
              autoComplete="off"
              spellCheck={false}
              placeholder="VC 1234 5678 9012"
              value={numberInput}
              onChange={(e) => {
                setNumberInput(e.target.value);
                setRecipient(null);
                setLookupError(null);
                resetAttempt();
              }}
              onKeyDown={(e) => {
                if (e.key === 'Enter') {
                  e.preventDefault();
                  void findRecipient();
                }
              }}
            />
            <button type="button" className="button" onClick={() => void findRecipient()} disabled={looking || numberInput.trim() === ''}>
              {looking ? 'Finding…' : 'Find account'}
            </button>
          </div>
        </Field>
        <ErrorNote error={lookupError} />
        {recipient && (
          <Note tone="ok" role="status">
            Found {formatAccountNumber(recipient.accountNumber)}. It holds {recipient.currency}.
          </Note>
        )}

        <Field id="amount" label={`Amount${from ? ` (${from.currency})` : ''}`} error={amountInput !== '' && amountMinor === null ? 'Enter an amount like 250 or 99.50.' : undefined}>
          <input
            id="amount"
            inputMode="decimal"
            autoComplete="off"
            placeholder="0.00"
            value={amountInput}
            onChange={(e) => {
              setAmountInput(e.target.value);
              resetAttempt();
            }}
            aria-invalid={amountInput !== '' && amountMinor === null}
            aria-describedby={amountInput !== '' && amountMinor === null ? 'amount-error' : undefined}
          />
        </Field>

        {problem && recipient && amountInput !== '' && <Note tone="warn">{problem}</Note>}

        <button type="submit" className="button button-primary" disabled={problem !== null}>
          Review transfer
        </button>
      </form>
    </div>
  );
}
