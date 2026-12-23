import type { ReactNode } from 'react';
import { describeError } from '../lib/errors';

export function ErrorNote({ error, onRetry }: { error: unknown; onRetry?: () => void }) {
  if (!error) return null;
  return (
    <div className="note note-error" role="alert">
      <span>{describeError(error)}</span>
      {onRetry && (
        <button type="button" className="link-button" onClick={onRetry}>
          Try again
        </button>
      )}
    </div>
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
