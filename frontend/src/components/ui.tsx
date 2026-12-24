import type { ReactNode } from 'react';
import { describeError } from '../lib/errors';

type Tone = 'error' | 'warn' | 'ok';

const NOTE_ICON: Record<Tone, string> = {
  // Drawn once, one 1.8px stroke: a cross in a circle, a triangle, a tick in a circle.
  error: 'M12 8v5M12 16.2v.1M12 3a9 9 0 100 18 9 9 0 000-18z',
  warn: 'M12 9v4.5M12 16.7v.1M10.3 4.4L2.8 17.5A2 2 0 004.5 20.5h15a2 2 0 001.7-3L13.7 4.4a2 2 0 00-3.4 0z',
  ok: 'M8 12.4l2.7 2.7L16.2 9.4M12 3a9 9 0 100 18 9 9 0 000-18z',
};

/** A message box. The icon means colour is never the only signal of what kind of message this is. */
export function Note({
  tone,
  role,
  children,
}: {
  tone: Tone;
  role?: 'alert' | 'status';
  children: ReactNode;
}) {
  return (
    <div className={`note note-${tone}`} role={role}>
      <svg className="note-icon" viewBox="0 0 24 24" aria-hidden="true">
        <path d={NOTE_ICON[tone]} />
      </svg>
      <div className="note-body">{children}</div>
    </div>
  );
}

export function ErrorNote({ error, onRetry }: { error: unknown; onRetry?: () => void }) {
  if (!error) return null;
  return (
    <Note tone="error" role="alert">
      <span>{describeError(error)}</span>
      {onRetry && (
        <>
          {' '}
          <button type="button" className="link-button" onClick={onRetry}>
            Try again
          </button>
        </>
      )}
    </Note>
  );
}

/** Grey placeholder rows with the same shape as real ledger rows, so the page does not jump when data arrives. */
export function RowsSkeleton({ label, rows = 3 }: { label: string; rows?: number }) {
  return (
    <div className="skeleton" role="status" aria-busy="true">
      <span className="sr-only">{label}</span>
      {Array.from({ length: rows }, (_, i) => (
        <div className="skeleton-row" aria-hidden="true" key={i}>
          <span className="skeleton-lines">
            <span className="skeleton-bar" style={{ width: `${34 - i * 4}%` }} />
            <span className="skeleton-bar skeleton-bar-short" />
          </span>
          <span className="skeleton-bar skeleton-bar-amount" />
        </div>
      ))}
    </div>
  );
}

export function ChevronRight() {
  return (
    <svg className="chevron" viewBox="0 0 24 24" aria-hidden="true">
      <path d="M9 5.5l6.5 6.5L9 18.5" />
    </svg>
  );
}

export function Spinner({ label = 'Loading' }: { label?: string }) {
  return (
    <p className="loading" role="status">
      <span className="loading-dot" aria-hidden="true" />
      {label}
    </p>
  );
}

export function Empty({ title, children }: { title: string; children?: ReactNode }) {
  return (
    <div className="empty">
      <p className="empty-title">{title}</p>
      {children && <p className="empty-body">{children}</p>}
    </div>
  );
}

export function Field(props: {
  id: string;
  label: string;
  hint?: string;
  error?: string;
  children: ReactNode;
}) {
  return (
    <div className="field">
      <label htmlFor={props.id}>{props.label}</label>
      {props.children}
      {props.hint && !props.error && <p className="field-hint">{props.hint}</p>}
      {props.error && (
        <p className="field-error" id={`${props.id}-error`}>
          {props.error}
        </p>
      )}
    </div>
  );
}

/** The brass combination dial: it turns while a transfer is going through, then clicks shut. */
export function LockDial({ state }: { state: 'turning' | 'locked' }) {
  return (
    <svg className={`dial dial-${state}`} viewBox="0 0 96 96" role="img" aria-label={state === 'locked' ? 'Done' : 'Sending'}>
      <circle cx="48" cy="48" r="42" className="dial-ring" />
      <g className="dial-ticks">
        {Array.from({ length: 24 }, (_, i) => (
          <line key={i} x1="48" y1="9" x2="48" y2={i % 6 === 0 ? 18 : 14} transform={`rotate(${i * 15} 48 48)`} />
        ))}
      </g>
      <circle cx="48" cy="48" r="22" className="dial-core" />
      <path d="M38 48.5l7 7 13-14" className="dial-check" />
    </svg>
  );
}
