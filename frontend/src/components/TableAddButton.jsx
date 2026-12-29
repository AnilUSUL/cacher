export default function TableAddButton({ disabled, onClick }) {
  return <button type="button" className="table-add-button" aria-label="Yeni kayıt" title="Yeni kayıt" disabled={disabled} onClick={onClick}>
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      <path d="M9 3h6v6h6v6h-6v6H9v-6H3V9h6Z" />
    </svg>
  </button>;
}
