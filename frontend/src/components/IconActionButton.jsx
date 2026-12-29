export default function IconActionButton({ action, label, disabled, onClick }) {
  return <button type="button" className={`icon-action-button icon-action-${action}`} aria-label={label} title={label} disabled={disabled} onClick={onClick}>
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      {action === 'edit'
        ? <><path d="m15 5 4 4M4 20l4.5-1L20 7.5a2.8 2.8 0 0 0-4-4L4.5 15Z" /><path d="m4.5 15 4.5 4" /></>
        : <><path d="M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13M10 11v5M14 11v5" /></>}
    </svg>
  </button>;
}
