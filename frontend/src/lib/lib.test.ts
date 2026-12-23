import { describe, expect, it } from 'vitest';
import { formatAccountNumber, isValidAccountNumber, normalizeAccountNumber } from './accountNumber';
import { formatMoney, MAX_AMOUNT_MINOR, parseAmountToMinor } from './money';

describe('parseAmountToMinor', () => {
  it.each([
    ['1', 100],
    ['1.5', 150],
    ['1.05', 105],
    ['0.01', 1],
    ['1250.50', 125050],
    ['  42  ', 4200],
    ['1000000000', 100_000_000_000],
  ])('turns %s into %i minor units', (input, expected) => {
    expect(parseAmountToMinor(input)).toBe(expected);
  });

  it.each(['', '0', '0.00', '-5', '1.234', '1,000', 'abc', '1e3', '.5', '5.', '1000000000.01', '12345678901'])(
    'rejects %j',
    (input) => {
      expect(parseAmountToMinor(input)).toBeNull();
    },
  );

  it('never suffers float rounding (0.1 + 0.2 style errors)', () => {
    // 19.99 * 100 === 1998.9999999999998 in floating point; string maths gives exactly 1999.
    expect(parseAmountToMinor('19.99')).toBe(1999);
    expect(parseAmountToMinor('1.15')).toBe(115);
    expect(parseAmountToMinor('8.2')).toBe(820);
  });

  it('stays within the backend cap', () => {
    expect(parseAmountToMinor('1000000000')).toBe(MAX_AMOUNT_MINOR);
    expect(parseAmountToMinor('1000000000.01')).toBeNull();
  });
});

describe('formatMoney', () => {
  it('formats minor units with the right symbol', () => {
    expect(formatMoney(125050, 'USD', 'en-US')).toBe('$1,250.50');
    expect(formatMoney(5, 'EUR', 'en-US')).toBe('€0.05');
    expect(formatMoney(12345678, 'INR', 'en-IN')).toBe('₹1,23,456.78');
  });

  it('formats negative amounts', () => {
    expect(formatMoney(-250, 'USD', 'en-US')).toBe('-$2.50');
  });
});

describe('account numbers', () => {
  it('normalises pasted numbers', () => {
    expect(normalizeAccountNumber(' vc 1234-5678 9012 ')).toBe('VC123456789012');
  });

  it('validates the VC + 12 digits shape', () => {
    expect(isValidAccountNumber('VC123456789012')).toBe(true);
    expect(isValidAccountNumber('VC12345678901')).toBe(false);
    expect(isValidAccountNumber('XX123456789012')).toBe(false);
    expect(isValidAccountNumber('SYSTEM-INR-0001')).toBe(false);
  });

  it('groups digits for reading and leaves other numbers alone', () => {
    expect(formatAccountNumber('VC123456789012')).toBe('VC 1234 5678 9012');
    expect(formatAccountNumber('SYSTEM-INR-0001')).toBe('SYSTEM-INR-0001');
  });
});
