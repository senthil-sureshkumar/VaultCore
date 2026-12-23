import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { session } from '../api/session';
import { SendPage } from './SendPage';

const ALICE = { id: 'a-1', accountNumber: 'VC111111111111', currency: 'INR', status: 'ACTIVE', balanceMinor: 500_000 };
const BOB = { id: 'b-1', accountNumber: 'VC222222222222', currency: 'INR', status: 'ACTIVE' };
const BOB_USD = { id: 'b-2', accountNumber: 'VC333333333333', currency: 'USD', status: 'ACTIVE' };
const TRANSFER = {
  id: 't-1',
  fromAccountId: 'a-1',
  toAccountId: 'b-1',
  amountMinor: 25_000,
  currency: 'INR',
  status: 'COMPLETED',
  createdAt: '2026-12-23T06:00:00Z',
};

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });

let transferKeys: string[] = [];
let transferResponses: Array<() => Response | Promise<Response>> = [];

beforeEach(() => {
  transferKeys = [];
  transferResponses = [];
  session.set({ accessToken: 'tok', refreshToken: 'ref' });
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url === '/api/accounts') return json([ALICE]);
      if (url.includes('lookup?accountNumber=VC222222222222')) return json(BOB);
      if (url.includes('lookup?accountNumber=VC333333333333')) return json(BOB_USD);
      if (url.includes('lookup')) return json({ status: 404, message: 'Account not found' }, 404);
      if (url === '/api/transfers') {
        transferKeys.push(new Headers(init?.headers).get('Idempotency-Key') ?? '');
        const next = transferResponses.shift();
        if (!next) throw new Error('unexpected transfer call');
        return next();
      }
      throw new Error(`unexpected ${url}`);
    }),
  );
});

afterEach(() => {
  vi.unstubAllGlobals();
  session.clear();
  sessionStorage.clear();
});

async function fillAndReview(user: ReturnType<typeof userEvent.setup>, number = 'VC222222222222', amount = '250') {
  render(
    <MemoryRouter>
      <SendPage />
    </MemoryRouter>,
  );
  await screen.findByLabelText('From');
  await user.type(screen.getByLabelText('To account number'), number);
  await user.click(screen.getByRole('button', { name: 'Find account' }));
  await screen.findByText(/Found VC/);
  await user.type(screen.getByLabelText(/^Amount/), amount);
  await user.click(screen.getByRole('button', { name: 'Review transfer' }));
}

describe('SendPage', () => {
  it('sends the right amount in minor units with an Idempotency-Key and shows the receipt', async () => {
    const user = userEvent.setup();
    transferResponses.push(() => json(TRANSFER, 201));
    await fillAndReview(user);

    await user.click(await screen.findByRole('button', { name: /^Send/ }));

    expect(await screen.findByRole('heading', { name: 'Money sent' })).toBeInTheDocument();
    expect(transferKeys).toHaveLength(1);
    expect(transferKeys[0]).toMatch(/^[0-9a-f-]{36}$/);
    const body = JSON.parse(vi.mocked(fetch).mock.calls.find((c) => String(c[0]) === '/api/transfers')![1]!.body as string);
    expect(body).toEqual({ fromAccountId: 'a-1', toAccountId: 'b-1', amountMinor: 25_000 });
  });

  it('retries after a network failure with the SAME key, so the money cannot move twice', async () => {
    const user = userEvent.setup();
    transferResponses.push(
      () => {
        throw new TypeError('Failed to fetch');
      },
      () => json(TRANSFER, 200), // the server already had it: 200 instead of 201
    );
    await fillAndReview(user);

    await user.click(await screen.findByRole('button', { name: /^Send/ }));
    expect(await screen.findByRole('alert')).toHaveTextContent(/trying again will not send it twice/i);
    await user.click(screen.getByRole('button', { name: 'Try again' }));

    expect(await screen.findByRole('heading', { name: 'Already sent' })).toBeInTheDocument();
    expect(transferKeys).toHaveLength(2);
    expect(transferKeys[0]).toBe(transferKeys[1]);
  });

  it('uses a fresh key when the amount changes between attempts', async () => {
    const user = userEvent.setup();
    transferResponses.push(
      () => {
        throw new TypeError('Failed to fetch');
      },
      () => json({ ...TRANSFER, amountMinor: 30_000 }, 201),
    );
    await fillAndReview(user);
    await user.click(await screen.findByRole('button', { name: /^Send/ }));
    await screen.findByRole('alert');

    await user.click(screen.getByRole('button', { name: 'Edit details' }));
    const amount = screen.getByLabelText(/^Amount/);
    await user.clear(amount);
    await user.type(amount, '300');
    await user.click(screen.getByRole('button', { name: 'Review transfer' }));
    await user.click(await screen.findByRole('button', { name: /^Send/ }));

    await screen.findByRole('heading', { name: 'Money sent' });
    expect(transferKeys[0]).not.toBe(transferKeys[1]);
  });

  it('shows a plain message for a definite rejection and does not claim the money may have left', async () => {
    const user = userEvent.setup();
    transferResponses.push(() => json({ status: 422, message: 'Insufficient funds' }, 422));
    await fillAndReview(user);

    await user.click(await screen.findByRole('button', { name: /^Send/ }));

    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('Insufficient funds');
    expect(alert).not.toHaveTextContent(/will not send it twice/i);
  });

  it('blocks a currency mismatch before anything is sent', async () => {
    const user = userEvent.setup();
    render(
      <MemoryRouter>
        <SendPage />
      </MemoryRouter>,
    );
    await screen.findByLabelText('From');
    await user.type(screen.getByLabelText('To account number'), 'VC333333333333');
    await user.click(screen.getByRole('button', { name: 'Find account' }));
    await screen.findByText(/Found VC/);
    await user.type(screen.getByLabelText(/^Amount/), '10');

    expect(screen.getByText(/That account holds USD/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Review transfer' })).toBeDisabled();
  });

  it('blocks an amount larger than the balance and rejects malformed amounts', async () => {
    const user = userEvent.setup();
    await fillAndReview(user, 'VC222222222222', '999999');
    expect(screen.getByText(/You only have/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Review transfer' })).toBeDisabled();

    const amount = screen.getByLabelText(/^Amount/);
    await user.clear(amount);
    await user.type(amount, '12.345');
    expect(screen.getAllByText(/Enter an amount like/).length).toBeGreaterThan(0);
  });

  it('says so when no account has that number', async () => {
    const user = userEvent.setup();
    render(
      <MemoryRouter>
        <SendPage />
      </MemoryRouter>,
    );
    await screen.findByLabelText('From');
    await user.type(screen.getByLabelText('To account number'), 'VC999999999999');
    await user.click(screen.getByRole('button', { name: 'Find account' }));

    await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('No account has that number.'));
  });
});
