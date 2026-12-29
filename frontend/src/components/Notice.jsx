import { useEffect, useRef } from 'react';

export default function Notice({ title, message, type = 'error', children, onDismiss }) {
  const box = useRef(null);
  useEffect(() => {
    box.current?.focus({ preventScroll: true });
    window.scrollTo({ top: 0, left: 0, behavior: window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth' });
  }, [title, message]);
  return <div ref={box} tabIndex={-1} className={`save-success ${type === 'error' ? 'save-warning' : type === 'success' ? '' : 'notice-info'}`}
    role={type === 'error' ? 'alert' : 'status'} aria-live={type === 'error' ? 'assertive' : 'polite'} aria-atomic="true">
    <span className="save-success-icon" aria-hidden="true">{type === 'error' ? '!' : type === 'success' ? '✓' : 'i'}</span>
    <div className="save-success-copy">{title && <h2>{title}</h2>}<p>{message}</p>{children}</div>
    {onDismiss && <button className="save-success-close" aria-label="Bildirimi kapat" onClick={onDismiss}>×</button>}
  </div>;
}
