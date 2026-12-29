import { verifySubmission } from './operationTypes.js';
import useSingleDelete from './hooks/useSingleDelete.js';
import SingleDelete from './components/SingleDelete.jsx';
import TableAddButton from './components/TableAddButton.jsx';
import IconActionButton from './components/IconActionButton.jsx';
import { useEffect, useState } from 'react';
import Notice from './components/Notice.jsx';
import { operationAccess } from './permissions.js';
import { confirmDiscardChanges } from './unsavedChanges.js';

const optionLabel = item => item.name && item.name !== item.code ? `${item.code ?? '—'} · ${item.name}` : item.code || item.name || `#${item.id}`;
const emptyDraft = () => ({ clientId: '', externalServiceId: '', cacheSeconds: '', connectTimeout: '', socketTimeout: '' });

export default function StalenessWorkspace({ api, permissions, onEditingChange }) {
  const access = operationAccess(permissions);
  const [filters, setFilters] = useState({ clientId: '', externalServiceId: '' });
  const [query, setQuery] = useState({ clientId: '', externalServiceId: '', page: 0 });
  const [revision, setRevision] = useState(0);
  const [data, setData] = useState(null);
  const [options, setOptions] = useState({ clients: [], externalServices: [] });
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [uncertain, setUncertain] = useState(false);
  const [notice, setNotice] = useState(null);
  const [draft, setDraft] = useState(null);
  const [original, setOriginal] = useState(null);
  const dirty = !!draft && Object.keys(emptyDraft()).some(key => String(draft[key]) !== String(original?.[key] ?? ''));
  useEffect(() => {
    onEditingChange?.({ dirty, busy });
    return () => onEditingChange?.({ dirty: false, busy: false });
  }, [dirty, busy, onEditingChange]);
  useEffect(() => {
    if (!dirty && !busy) return;
    const warn = event => { event.preventDefault(); event.returnValue = ''; };
    window.addEventListener('beforeunload', warn);
    return () => window.removeEventListener('beforeunload', warn);
  }, [dirty, busy]);
  useEffect(() => {
    if (!access.read) return;
    let live = true;
    setLoading(true);
    const params = new URLSearchParams({ page: String(query.page) });
    if (query.clientId) params.set('clientId', query.clientId);
    if (query.externalServiceId) params.set('externalServiceId', query.externalServiceId);
    Promise.all([api(`/service-usages?${params}`), api('/service-usages/options')]).then(([list, choices]) => {
      if (!live) return;
      if (!Array.isArray(list?.content) || !Array.isArray(choices?.clients) || !Array.isArray(choices?.externalServices)) throw new Error('Liste bilgileri alınamadı. Tekrar deneyin.');
      if (query.page > 0 && list.content.length === 0) { setQuery(value => ({ ...value, page: query.page - 1 })); return; }
      setData(list); setOptions(choices); setUncertain(false);
    }).catch(error => { if (live) { setData(null); setNotice({ type: 'error', message: error.message }); } })
      .finally(() => { if (live) setLoading(false); });
    return () => { live = false; };
  }, [api, query, revision, access.read]);

  const refresh = () => setRevision(value => value + 1);
  const deletion = useSingleDelete({ api, endpoint: '/service-usages', data, enabled: access.update,
    blocked: loading || uncertain || !!draft, busy, setBusy, setUncertain, setNotice, refresh,
    label: row => `${optionLabel(row.client)} / ${optionLabel(row.externalService)}` });
  if (!access.read) return <Notice message="Bu ekranı görüntüleme yetkiniz bulunmuyor." />;
  const discard = () => { if (busy || deletion.confirming || (dirty && !confirmDiscardChanges())) return false; setDraft(null); setOriginal(null); return true; };
  const edit = row => {
    const value = { id: row.id, version: row.version, clientId: String(row.client.id), externalServiceId: String(row.externalService.id),
      cacheSeconds: row.cacheSeconds ?? '', connectTimeout: row.connectTimeout ?? '', socketTimeout: row.socketTimeout ?? '' };
    setOriginal(value); setDraft(value);
  };
  const change = event => setDraft(value => ({ ...value, [event.target.name]: event.target.value }));
  async function save(event) {
    event.preventDefault();
    if (!access.update || busy || deletion.confirming || uncertain || !draft || !dirty) return;
    setBusy(true); setNotice(null);
    const numberOrNull = value => value === '' ? null : Number(value);
    const body = { clientId: Number(draft.clientId), externalServiceId: Number(draft.externalServiceId), cacheSeconds: Number(draft.cacheSeconds),
      connectTimeout: numberOrNull(draft.connectTimeout), socketTimeout: numberOrNull(draft.socketTimeout), ...(draft.id ? { version: draft.version } : {}) };
    try {
      const submission = verifySubmission(await api(draft.id ? `/service-usages/${draft.id}` : '/service-usages', draft.id ? 'PUT' : 'POST', body));
      setNotice({ type: 'success', message: `Talep onaya gönderildi. Talep No: ${submission.requestId}. Farklı bir yetkili onayladığında uygulanacak.` });
      setDraft(null); refresh();
    } catch (error) {
      setUncertain(!!error.uncertain);
      setNotice({ type: 'error', message: error.message + (error.uncertain ? ' İşlem sonucunu doğrulamak için listeyi yenileyin.' : '') });
    } finally { setBusy(false); }
  }

  const selectOptions = items => items.map(item => <option key={item.id} value={item.id}>{optionLabel(item)}</option>);
  const editorRow = draft && <tr key={draft.id ?? 'new'} className="usage-edit-row" aria-label={draft.id ? 'Düzenlenen kayıt' : 'Yeni kayıt'}>
    <td><select aria-label="Client" autoFocus name="clientId" value={draft.clientId} onChange={change} required disabled={busy || deletion.confirming || uncertain}><option value="">Seçiniz</option>{selectOptions(options.clients)}</select></td>
    <td><select aria-label="External Service" name="externalServiceId" value={draft.externalServiceId} onChange={change} required disabled={busy || deletion.confirming || uncertain}><option value="">Seçiniz</option>{selectOptions(options.externalServices)}</select></td>
    <td><input aria-label="Cache Süresi (saniye)" name="cacheSeconds" type="number" min="0" max="3153600000" step="1" required value={draft.cacheSeconds} onChange={change} disabled={busy || deletion.confirming || uncertain} /></td>
    <td><input aria-label="Connection Timeout" name="connectTimeout" type="number" min="0" max="2147483647" step="1" value={draft.connectTimeout} onChange={change} disabled={busy || deletion.confirming || uncertain} /></td>
    <td><input aria-label="Socket Timeout" name="socketTimeout" type="number" min="0" max="2147483647" step="1" value={draft.socketTimeout} onChange={change} disabled={busy || deletion.confirming || uncertain} /></td>
    <td><div className="usage-actions"><button type="submit" disabled={busy || deletion.confirming || uncertain || !dirty}>{busy ? 'Gönderiliyor…' : 'Onaya gönder'}</button>
      <button type="button" className="secondary" disabled={busy || deletion.confirming} onClick={discard}>Vazgeç</button></div></td>
  </tr>;
  return <section className="panel staleness-workspace" aria-labelledby="staleness-title">
    <div className="approval-title"><h2 id="staleness-title">Bayatlama</h2>
    </div>
    {notice && <Notice {...notice} onDismiss={() => setNotice(null)} />}
    <form className="approval-filters" onSubmit={event => { event.preventDefault(); if (discard()) setQuery({ ...filters, page: 0 }); }}>
      <div><label htmlFor="usage-client-filter">Client</label><select id="usage-client-filter" value={filters.clientId} disabled={busy || deletion.confirming}
        onChange={event => setFilters(value => ({ ...value, clientId: event.target.value }))}><option value="">Tümü</option>{selectOptions(options.clients)}</select></div>
      <div><label htmlFor="usage-service-filter">External Service</label><select id="usage-service-filter" value={filters.externalServiceId} disabled={busy || deletion.confirming}
        onChange={event => setFilters(value => ({ ...value, externalServiceId: event.target.value }))}><option value="">Tümü</option>{selectOptions(options.externalServices)}</select></div>
      <div className="filter-actions"><button disabled={busy || deletion.confirming || loading}>Filtrele</button><button type="button" className="secondary" disabled={busy || deletion.confirming || loading}
        onClick={() => { if (discard()) { setFilters({ clientId: '', externalServiceId: '' }); setQuery({ clientId: '', externalServiceId: '', page: 0 }); } }}>Temizle</button>
        <button type="button" className="secondary" disabled={busy || deletion.confirming || loading} onClick={() => { if (discard()) refresh(); }}>Listeyi yenile</button></div>
    </form>
    {access.update && data && <SingleDelete deletion={deletion} />}
    {loading ? <p role="status">Kayıtlar yükleniyor…</p> : data && <>
      <form onSubmit={save} aria-label={draft ? (draft.id ? 'Bayatlama tanımını düzenle' : 'Bayatlama tanımı ekle') : 'Bayatlama tanımları'}>
        <div className="request-table-scroll"><table className="request-table usage-table"><caption className="sr-only">Bayatlama tanımları</caption>
          <thead><tr><th scope="col">Client</th><th scope="col">External Service Code</th><th scope="col">Cache Süresi (saniye)</th><th scope="col">Connection Timeout</th><th scope="col">Socket Timeout</th>{access.update && <th scope="col"><div className="table-actions-heading"><span>İşlemler</span>
            <TableAddButton disabled={busy || deletion.confirming || uncertain || !!draft}
              onClick={() => { setDraft(emptyDraft()); setOriginal(emptyDraft()); }} />
          </div></th>}</tr></thead>
          <tbody>
            {draft && !draft.id && access.update && editorRow}
            {data.content.map(row => draft?.id === row.id && access.update ? editorRow : <tr key={row.id}>
              <td>{optionLabel(row.client)}</td><td>{row.externalService?.code ?? '—'}</td><td>{row.cacheSeconds ?? '—'}</td><td>{row.connectTimeout ?? '—'}</td><td>{row.socketTimeout ?? '—'}</td>
              {access.update && <td><div className="usage-actions"><IconActionButton action="edit" disabled={busy || deletion.confirming || uncertain || !!draft} onClick={() => edit(row)} label={`Düzenle: ${optionLabel(row.client)} / ${optionLabel(row.externalService)}`} />
                <IconActionButton action="delete" disabled={deletion.disabled || deletion.confirming}
                  onClick={() => deletion.open(row)} label={`Sil: ${optionLabel(row.client)} / ${optionLabel(row.externalService)} (#${row.id})`} /></div></td>}
            </tr>)}
          </tbody>
        </table></div>
        {draft && <p className="hint">Cache süresi saniye cinsindedir; 0 cache kullanımını kapatır. Süre değişikliği bu tanıma bağlı mevcut ortak cache kayıtlarının geçerliliğini de etkiler.</p>}
      </form>
      {!data.content.length && !draft && <p role="status">Filtrelere uygun kayıt bulunamadı.</p>}
      <div className="request-pagination"><span>{data.totalElements} kayıt · Sayfa {data.number + 1} / {Math.max(1, data.totalPages)}</span>
        <button type="button" className="secondary" disabled={busy || deletion.confirming || query.page === 0} onClick={() => { if (discard()) setQuery(value => ({ ...value, page: value.page - 1 })); }}>Önceki</button>
        <button type="button" className="secondary" disabled={busy || deletion.confirming || query.page + 1 >= data.totalPages} onClick={() => { if (discard()) setQuery(value => ({ ...value, page: value.page + 1 })); }}>Sonraki</button></div>
    </>}
  </section>;
}
