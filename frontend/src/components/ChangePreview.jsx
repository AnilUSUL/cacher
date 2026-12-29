import { useMemo } from 'react';
import { jsonDiff } from '../jsonDiff.js';

export function DiffContent({ lines, label }) {
  return <pre className="diff-content" aria-label={label}>{lines.map((line, i) => <span key={i} className={`diff-line ${line.change ? `diff-${line.change}` : ''}`}><span className="diff-marker" aria-hidden="true">{line.change === 'added' ? '+' : line.change === 'removed' ? '−' : ' '}</span><span>{line.text}</span></span>)}</pre>;
}

export default function ChangePreview({ pending, disabled, onConfirm, canUpdate = false, uncertain = false }) {
  const diff = useMemo(() => jsonDiff(pending.beforeContent, pending.afterContent), [pending.beforeContent, pending.afterContent]);
  if (!canUpdate) return <p role="alert">Bu kaydı güncelleme yetkiniz bulunmuyor.</p>;
  return <section className="panel" aria-label="Değişiklik önizlemesi">
    <h2>Karşılaştır ve Gönder</h2>
    {uncertain && <p className="preview-notice" role="status">Gönderim sonucu henüz doğrulanamadı. Aynı talebi yeniden gönderebilirsiniz.</p>}
    <details className="help-details">
      <summary>Karşılaştırma nasıl okunur?</summary>
      <p className="diff-legend"><span className="diff-added">+ Eklenen / yeni değer</span> <span className="diff-removed">− Kaldırılan / eski değer</span></p>
      <p className="hint">Değişen değerlerin eski hali kırmızı, yeni hali yeşildir. JSON alan sırası ve boşluk farkları işaretlenmez; diziler sıra numarasına göre karşılaştırılır.</p>
    </details>
    <div className="comparison"><div><h3>Önce</h3><DiffContent lines={diff.before} label="Önceki JSON farkları" /></div><div><h3>Sonra</h3><DiffContent lines={diff.after} label="Yeni JSON farkları" /></div></div>
    <button disabled={disabled} onClick={onConfirm}>{uncertain ? 'Gönderimi yeniden dene' : 'Onaya gönder'}</button>
  </section>;
}
