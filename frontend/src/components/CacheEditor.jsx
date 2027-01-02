import { pretty } from '../api.js';

export default function CacheEditor({ selected, replacement, reason, refreshRequired, expired = false, disabled, onReplacement, onReason, onPreview, canUpdate = false, canUpdatePermission = false }) {
  const locked = disabled || !selected || !canUpdate || expired;
  return <section className="panel">
    <h2>{canUpdate && !expired ? 'Düzenle' : 'Görüntüleme'}</h2>
    {selected?.clientCode && <p className="hint">Client: {selected.clientCode}</p>}
    {expired && <p role="alert">Cache kaydının geçerlilik süresi dolmuş. Bu kayıt yalnızca görüntülenebilir; düzenlenemez veya onaya gönderilemez. Harici servis üzerinden yeni bir yanıt alındıktan sonra yeniden sorgulayın.</p>}
    <form onSubmit={event => { if (canUpdate && !expired) onPreview(event); else event.preventDefault(); }}>
      <label htmlFor="current">Mevcut response</label><textarea id="current" rows={9} readOnly placeholder={refreshRequired ? 'Güncel response alınamadı. Tekrar dene düğmesini kullanın.' : ''} value={selected && !refreshRequired ? pretty(selected.content) : ''} />
      {canUpdate ? <>
      <label htmlFor="replacement">Yeni response (JSON)</label><textarea id="replacement" rows={9} maxLength={100000} spellCheck={false} disabled={locked} required placeholder='{"result":"yeni değer"}' value={replacement} onChange={e => onReplacement(e.target.value)} />
      <label htmlFor="reason">Değişiklik gerekçesi</label><input id="reason" maxLength={1000} disabled={locked} aria-required="true" placeholder="Bu kayıt neden güncelleniyor?" value={reason} onChange={e => onReason(e.target.value)} />
      <p className="hint">Değişiklik başka bir yetkili kullanıcı onayladıktan sonra uygulanır ve yalnızca bu client’ın cache kaydını etkiler. Diğer client’lar etkilenmez. Cache’in mevcut geçerlilik süresi korunur.</p>
      <button type="submit" disabled={locked || !replacement.trim()}>Değişikliği önizle</button>
      </> : <p className="hint">{expired ? 'Süresi dolan kayıt salt okunur olarak gösteriliyor.' : canUpdatePermission ? 'Bu kayıt görüntüleme modunda açıldı.' : 'Bu kaydı görüntüleyebilirsiniz. Güncelleme yetkiniz bulunmuyor.'}</p>}
    </form>
  </section>;
}
