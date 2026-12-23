export type Currency = 'INR' | 'USD' | 'EUR';
export const CURRENCIES: Currency[] = ['INR', 'USD', 'EUR'];

/** Same cap as the backend (1,000,000,000.00 in minor units), so the UI never sends what the API rejects. */
export const MAX_AMOUNT_MINOR = 100_000_000_000;

/**
 * Turns what a person typed ("1250.50") into integer minor units (125050) using string maths only.
 * Floats are never involved: 0.1 + 0.2 style rounding errors cannot happen with money.
 * Returns null for anything that is not a positive amount with at most two decimals.
 */
export function parseAmountToMinor(input: string): number | null {
  const match = /^(\d{1,10})(?:\.(\d{1,2}))?$/.exec(input.trim());
  if (!match) {
    return null;
  }
  const whole = match[1] ?? '0';
  const fraction = (match[2] ?? '').padEnd(2, '0');
  const minor = Number(whole) * 100 + Number(fraction);
  return minor > 0 && minor <= MAX_AMOUNT_MINOR ? minor : null;
}

/** 12345 + INR -> "₹123.45". The locale only affects separators and symbol placement. */
export function formatMoney(minor: number, currency: Currency | string, locale?: string): string {
  return new Intl.NumberFormat(locale, { style: 'currency', currency }).format(minor / 100);
}

/** Same grouping, no currency symbol. Used where the currency is not known (reconciliation report). */
export function formatPlain(minor: number, locale?: string): string {
  return new Intl.NumberFormat(locale, { minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(minor / 100);
}
