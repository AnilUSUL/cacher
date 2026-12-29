import { verifySubmission } from '../operationTypes.js';
import { useEffect, useRef, useState } from 'react';
import Notice from './Notice.jsx';
import SingleDelete from './SingleDelete.jsx';
import TableAddButton from './TableAddButton.jsx';
import IconActionButton from './IconActionButton.jsx';
import useSingleDelete from '../hooks/useSingleDelete.js';
import { operationAccess } from '../permissions.js';
import { confirmDiscardChanges } from '../unsavedChanges.js';

export default function DefinitionWorkspace({ api, permissions, onEditingChange, config }) {
  const { endpoint, id, title, caption, fields, singular } = config;
  const access = operationAccess(permissions);
  const [filters, setFilters] = useState({ code: '' });
  const [query, setQuery] = useState({ code: '', page: 0 });
  const [revision, setRevision] = useState(0);
  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [uncertain, setUncertain] = useState(false);
  const [notice, setNotice] = useState(null);
  const [draft, setDraft] = useState(null);
  const [original, setOriginal] = useState(null);
  const saving = useRef(false);
  const emptyDraft = () => Object.fromEntries(fields.map(field => [field.key, '']));
  const dirty = !!draft && fields.some(({ key }) => draft[key].trim() !== (original?.[key] ?? '').trim());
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
    if (query.code) params.set('code', query.code);
    api(`${endpoint}?${params}`).then(list => {
      if (!live) return;
      if (!Array.isArray(list?.content)) throw new Error('Liste bilgileri alınamadı. Tekrar deneyin.');
      if (query.page > 0 && list.content.length === 0) { setQuery(value => ({ ...value, page: query.page - 1 })); return; }
      setData(list); setUncertain(false);
    }).catch(error => { if (live) { setData(null); setNotice({ type: 'error', message: error.message }); } })
      .finally(() => { if (live) setLoading(false); });
    return () => { live = false; };
  }, [api, endpoint, query, revision, access.read]);

  const refresh = () => setRevision(value => value + 1);
  const deletion = useSingleDelete({ api, endpoint, data, enabled: access.update,
    blocked: loading || uncertain || !!draft, busy, setBusy, setUncertain, setNotice, refresh, label: row => row.code });
  if (!access.read) return <Notice message="Bu ekranı görüntüleme yetkiniz bulunmuyor." />;
  const discard = () => {
    if (busy || deletion.confirming || (dirty && !confirmDiscardChanges())) return false;
    setDraft(null); setOriginal(null); return true;
  };
  const edit = row => {
    const value = { id: row.id, version: row.version, ...Object.fromEntries(fields.map(({ key }) => [key, row[key] ?? ''])) };
    setOriginal(value); setDraft(value);
  };
  async function save(event) {
    event.preventDefault();
    if (!access.update || saving.current || busy || deletion.confirming || uncertain || !draft || !dirty) return;
    const body = Object.fromEntries(fields.map(({ key }) => [key, draft[key].trim()]));
    if (fields.some(({ key, maxLength }) => !body[key] || body[key].length > maxLength)) {
      setNotice({ type: 'error', message: 'Code ve Name alanlarını, dış servis için ayrıca URL alanını geçerli değerlerle doldurun.' }); return;
    }
    if (body.url) {
      try {
        const url = new URL(body.url);
        if (!['http:', 'https:'].includes(url.protocol) || !url.hostname || url.username || url.password || url.hash || url.port === '0') throw new Error();
      } catch { setNotice({ type: 'error', message: 'Geçerli bir http:// veya https:// servis URL’i girin.' }); return; }
    }
    if (draft.id) body.version = draft.version;
    saving.current = true; setBusy(true); setNotice(null);
    try {
      const submission = verifySubmission(await api(draft.id ? `${endpoint}/${draft.id}` : endpoint, draft.id ? 'PUT' : 'POST', body));
      setNotice({ type: 'success', message: `Talep onaya gönderildi. Talep No: ${submission.requestId}. Farklı bir yetkili onayladığında uygulanacak.` });
      setDraft(null); setOriginal(null); refresh();
    } catch (error) {
      setUncertain(!!error.uncertain);
      setNotice({ type: 'error', message: error.message + (error.uncertain ? ' İşlem sonucunu doğrulamak için listeyi yenileyin.' : '') });
    } finally { saving.current = false; setBusy(false); }
  }
  const blocked = busy || deletion.confirming;
  const editorRow = draft && <tr key={draft.id ?? 'new'} className="usage-edit-row" aria-label={draft.id ? 'Düzenlenen kayıt' : 'Yeni kayıt'}>
    {fields.map(({ key, label, maxLength, type }, index) => <td key={key}><input aria-label={`Kayıt ${label}`} autoFocus={index === 0} name={key}
      value={draft[key]} maxLength={maxLength} type={type ?? 'text'} required disabled={blocked || uncertain}
      onChange={event => setDraft(value => ({ ...value, [key]: event.target.value }))} /></td>)}
    <td><div className="usage-actions"><button type="submit" disabled={blocked || uncertain || !dirty}>{busy ? 'Gönderiliyor…' : 'Onaya gönder'}</button>
      <button type="button" className="secondary" disabled={blocked} onClick={discard}>Vazgeç</button></div></td>
  </tr>;
  return <section className={`panel ${id}-workspace`} aria-labelledby={`${id}-title`} aria-busy={busy}>
    <div className="approval-title"><h2 id={`${id}-title`}>{title}</h2></div>
    {notice && <Notice {...notice} onDismiss={() => setNotice(null)} />}
    <form className="approval-filters" onSubmit={event => { event.preventDefault(); if (!loading && discard()) setQuery({ ...filters, page: 0 }); }}>
      <div><label htmlFor={`${id}-code-filter`}>Code</label><input id={`${id}-code-filter`} value={filters.code} maxLength={64} disabled={blocked}
        onChange={event => setFilters({ code: event.target.value })} /></div>
      <div className="filter-actions"><button disabled={blocked || loading}>Filtrele</button><button type="button" className="secondary" disabled={blocked || loading}
        onClick={() => { if (discard()) { setFilters({ code: '' }); setQuery({ code: '', page: 0 }); } }}>Temizle</button>
        <button type="button" className="secondary" disabled={blocked || loading} onClick={() => { if (discard()) refresh(); }}>Listeyi yenile</button></div>
    </form>
    {access.update && data && <SingleDelete deletion={deletion} />}
    {loading ? <p role="status">Kayıtlar yükleniyor…</p> : data && <>
      <form onSubmit={save} aria-label={draft ? `${singular} ${draft.id ? 'düzenle' : 'ekle'}` : caption}>
        <div className="request-table-scroll"><table className={`request-table ${id}-table`}><caption className="sr-only">{caption}</caption>
          <thead><tr>{fields.map(field => <th scope="col" key={field.key}>{field.label}</th>)}
            {access.update && <th scope="col"><div className="table-actions-heading"><span>İşlemler</span>
              <TableAddButton disabled={blocked || uncertain || !!draft}
                onClick={() => { setDraft(emptyDraft()); setOriginal(null); }} />
            </div></th>}</tr></thead>
          <tbody>
            {draft && !draft.id && access.update && editorRow}
            {data.content.map(row => draft?.id === row.id && access.update ? editorRow : <tr key={row.id}>
              {fields.map(({ key }) => <td key={key} className={key === 'url' ? 'service-url' : undefined}>{row[key] ?? '—'}</td>)}
              {access.update && <td><div className="usage-actions"><IconActionButton action="edit" disabled={blocked || uncertain || !!draft}
                onClick={() => edit(row)} label={`Düzenle: ${row.code}`} />
                <IconActionButton action="delete" disabled={deletion.disabled || deletion.confirming}
                  onClick={() => deletion.open(row)} label={`Sil: ${row.code} (#${row.id})`} /></div></td>}
            </tr>)}
          </tbody>
        </table></div>
      </form>
      {!data.content.length && !draft && <p role="status">Filtrelere uygun kayıt bulunamadı.</p>}
      <div className="request-pagination"><span>{data.totalElements} kayıt · Sayfa {data.number + 1} / {Math.max(1, data.totalPages)}</span>
        <button type="button" className="secondary" disabled={blocked || query.page === 0} onClick={() => { if (discard()) setQuery(value => ({ ...value, page: value.page - 1 })); }}>Önceki</button>
        <button type="button" className="secondary" disabled={blocked || query.page + 1 >= data.totalPages} onClick={() => { if (discard()) setQuery(value => ({ ...value, page: value.page + 1 })); }}>Sonraki</button></div>
    </>}
  </section>;
}
