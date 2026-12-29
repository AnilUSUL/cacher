import { useId } from 'react';

export default function SingleDelete({ deletion, deletesValues = false }) {
  const id = useId();
  if (!deletion.confirming) return null;
  return <div className="usage-editor" role="alertdialog" aria-labelledby={`${id}-title`} aria-describedby={`${id}-description`}>
    <h3 id={`${id}-title`}>Silme talebi onaya gönderilsin mi?</h3>
    <p id={`${id}-description`}>{deletion.selectedLabel} kaydı için silme talebi oluşturulacak. Kayıt, farklı bir yetkili onayladığında silinecek.{deletesValues ? ' Bu Yanıt şablonuna bağlı Item Path Value değerleri de onay sonrasında silinecek.' : ''}</p>
    <div className="usage-actions"><button type="button" disabled={deletion.disabled} onClick={deletion.remove}>{deletion.busy ? 'Gönderiliyor…' : 'Silme talebini gönder'}</button>
      <button type="button" className="secondary" disabled={deletion.busy} onClick={deletion.cancel}>Vazgeç</button></div>
  </div>;
}
