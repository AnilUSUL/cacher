import { useEffect, useState } from 'react';
import { operationAccess } from '../permissions.js';

export default function CacheLookup({ api, permissions, disabled, onSearch, serviceCode, onServiceCode, requestContent, onRequestContent }) {
  const [services, setServices] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [attempt, setAttempt] = useState(0);
  useEffect(() => {
    let active = true;
    setLoading(true); setError(null);
    api('/services').then(value => {
      if (!active) return;
      if (!Array.isArray(value) || value.some(code => typeof code !== 'string')) throw new Error('Servis listesi okunamadı.');
      setServices(operationAccess(permissions).read ? [...new Set(value.filter(code => code.trim()))] : []);
    }).catch(failure => { if (active) setError(failure.message); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [api, permissions, attempt]);
  return <section className="panel direct-lookup" aria-labelledby="lookup-title">
    <h2 id="lookup-title">Arama</h2>
    <p className="hint">Servisi seçip request body’nin tamamını JSON olarak girin. En güncel eşleşen istek kaydının cache yanıtı gösterilir.</p>
    {loading ? <p role="status">Servisler yükleniyor…</p> : error ? <div role="alert"><p>{error}</p><button type="button" className="secondary" disabled={disabled} onClick={() => setAttempt(value => value + 1)}>Servisleri tekrar yükle</button></div>
      : services.length === 0 ? <p role="status">Görüntüleme yetkinize uygun kayıtlı servis bulunamadı.</p> : null}
    <form onSubmit={event => { event.preventDefault(); if (!loading && !error && services.includes(serviceCode)) onSearch(serviceCode, requestContent); }}>
      <label htmlFor="lookup-service">Servis</label>
      <select id="lookup-service" value={serviceCode} required disabled={disabled || loading || !!error || !services.length} onChange={event => onServiceCode(event.target.value)}>
        <option value="">Servis seçin</option>
        {services.map(code => <option key={code} value={code}>{code}</option>)}
      </select>
      <label htmlFor="lookup-request">Request body (JSON)</label>
      <textarea id="lookup-request" rows={9} value={requestContent} maxLength={100000} required spellCheck={false} disabled={disabled}
        placeholder='{"alan":"değer"}' onChange={event => onRequestContent(event.target.value)} />
      <button type="submit" disabled={disabled || loading || !!error || !services.includes(serviceCode) || !requestContent.trim()}>Kaydı sorgula</button>
    </form>
  </section>;
}
