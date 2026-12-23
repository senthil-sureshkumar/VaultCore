const PATTERN = /^VC\d{12}$/;

/** Accepts "vc 1234 5678 9012", "VC-1234-5678-9012" and the like: people paste numbers with spaces. */
export function normalizeAccountNumber(input: string): string {
  return input.replace(/[\s-]/g, '').toUpperCase();
}

export function isValidAccountNumber(normalized: string): boolean {
  return PATTERN.test(normalized);
}

/** "VC123456789012" -> "VC 1234 5678 9012". Bank accounts are not shown to the user in this format. */
export function formatAccountNumber(number: string): string {
  if (!PATTERN.test(number)) {
    return number;
  }
  return `VC ${number.slice(2, 6)} ${number.slice(6, 10)} ${number.slice(10, 14)}`;
}

export function isSystemAccountNumber(number: string): boolean {
  return number.startsWith('SYSTEM-');
}
