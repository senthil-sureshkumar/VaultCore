import { ApiError, NetworkError } from '../api/client';

/** An error whose message is already written for the customer (our own validation and lookup results). */
export class FormProblem extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'FormProblem';
  }
}

/** Turns any thrown value into one sentence a customer can act on. */
export function describeError(error: unknown): string {
  if (error instanceof NetworkError || error instanceof FormProblem) {
    return error.message;
  }
  if (error instanceof ApiError) {
    if (error.status === 429) {
      const wait = error.retryAfterSeconds;
      return wait ? `Too many attempts. Try again in ${wait} seconds.` : 'Too many attempts. Try again shortly.';
    }
    if (error.status === 400 && error.fieldErrors) {
      const first = Object.entries(error.fieldErrors)[0];
      return first ? `${first[0]} ${first[1]}` : 'Check the details and try again.';
    }
    if (error.status >= 500) {
      return 'Something went wrong on our side. Try again in a moment.';
    }
    return error.message;
  }
  return 'Something went wrong. Try again.';
}

/**
 * True when we cannot know whether the server acted on the request (no answer, a server error, or "in progress").
 * For money transfers this is exactly when retrying with the SAME Idempotency-Key is the right move.
 */
export function outcomeIsUncertain(error: unknown): boolean {
  if (error instanceof NetworkError) {
    return true;
  }
  return error instanceof ApiError && (error.status >= 500 || error.status === 409 || error.status === 429);
}
