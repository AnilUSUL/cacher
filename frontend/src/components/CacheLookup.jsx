import { useEffect, useState } from 'react';
import { operationAccess } from '../permissions.js';

export default function CacheLookup({ api, permissions, disabled, onSearch, clientCode, onClientCode, serviceCode, onServiceCode, requestContent, onRequestContent }) {
  const [clients, setClients] = useState([]);
  const [services, setServices] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [attempt, setAttempt] = useState(0);
  useEffect(() => {
    let active = true;
    setLoading(true); setError(null);
    Promise.all([api('/client-codes'), api('/services')]).then(([clientValues, value]) => {
      if (!active) return;
      if (!Array.isArray(value) || value.some(code => typeof code !== 'string') || !Array.isArray(clientValues) || clientValues.some(code => typeof code !== 'string')) throw new Error('Client veya servis listesi okunamadı.');
      setClients(operationAccess(permissions).read ? [...new Set(clientValues.filter(code => code.trim()))] : []);
      setServices(operationAccess(permissions).read ? [...new Set(value.filter(code => code.trim()))] : []);
    }).catch(failure => { if (active) setError(failure.message); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [api, permissions, attempt]);
  return <section className="panel direct-lookup" aria-labelledby="lookup-title">
    <h2 id="lookup-title">Arama</h2>
    <p className="hint">Client ve servisi seçip request body’nin tamamını JSON olarak girin. Seçilen client’ın en güncel eşleşen istek kaydının cache yanıtı gösterilir.</p>
    {loading ? <p role="status">Servisler yükleniyor…</p> : error ? <div role="alert"><p>{error}</p><button type="button" className="secondary" disabled={disabled} onClick={() => setAttempt(value => value + 1)}>Servisleri tekrar yükle</button></div>
      : services.length === 0 ? <p role="status">Görüntüleme yetkinize uygun kayıtlı servis bulunamadı.</p> : null}
    <form onSubmit={event => { event.preventDefault(); if (!loading && !error && clients.includes(clientCode) && services.includes(serviceCode)) onSearch(clientCode, serviceCode, requestContent); }}>
      <label htmlFor="lookup-client">Client</label>
      <select id="lookup-client" value={clientCode} required disabled={disabled || loading || !!error || !clients.length} onChange={event => onClientCode(event.target.value)}>
        <option value="">Client seçin</option>
        {clients.map(code => <option key={code} value={code}>{code}</option>)}
      </select>
      <label htmlFor="lookup-service">Servis</label>
      <select id="lookup-service" value={serviceCode} required disabled={disabled || loading || !!error || !services.length} onChange={event => onServiceCode(event.target.value)}>
        <option value="">Servis seçin</option>
        {services.map(code => <option key={code} value={code}>{code}</option>)}
      </select>
      <label htmlFor="lookup-request">Request body (JSON)</label>
      <textarea id="lookup-request" rows={9} value={requestContent} maxLength={100000} required spellCheck={false} disabled={disabled}
        placeholder='{"alan":"değer"}' onChange={event => onRequestContent(event.target.value)} />
      <button type="submit" disabled={disabled || loading || !!error || !clients.includes(clientCode) || !services.includes(serviceCode) || !requestContent.trim()}>Kaydı sorgula</button>
    </form>
  </section>;
}
