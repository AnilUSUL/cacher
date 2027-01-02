import { operationTypes, definitionRequest } from './operationTypes.js';
import { useEffect, useMemo, useRef, useState } from 'react';
import { operationAccess } from './permissions.js';
import Notice from './components/Notice.jsx';
import { DiffContent } from './components/ChangePreview.jsx';
import { jsonDiff } from './jsonDiff.js';

export const changeStatuses = {
  DRAFT: 'Taslak', PENDING_APPROVAL: 'Onay bekliyor', APPROVED: 'Onaylandı',
  REJECTED: 'Reddedildi', STALE: 'Kayıt değişti / geçersiz', EXPIRED: 'Talep süresi doldu',
};
const date = value => value ? new Date(value).toLocaleString('tr-TR', { timeZone: 'Europe/Istanbul' }) : '—';
const sameOwner = (row, session) => row.actor === session.subject && row.actorIssuer === session.issuer;
function validSummary(row) {
  return row && typeof row.id === 'string' && row.id && Number.isSafeInteger(row.version) && row.version >= 0
    && (definitionRequest(row) ? Object.hasOwn(operationTypes, row.operationType) && row.cacheId == null : Number.isSafeInteger(row.cacheId) && row.cacheId > 0) && Object.hasOwn(changeStatuses, row.status)
    && typeof row.actor === 'string' && typeof row.actorIssuer === 'string';
}
function verifiedDetail(value, id) {
  if (!validSummary(value?.request) || value.request.id !== id
    || (['DRAFT', 'PENDING_APPROVAL'].includes(value.request.status) && !Number.isFinite(Date.parse(value.request.expiresAt)))
    || typeof value.beforeContent !== 'string' || typeof value.afterContent !== 'string') {
    throw Object.assign(new Error('Talep detayı doğrulanamadı.'), { uncertain: true });
  }
  return value;
}
export default function ApprovalWorkspace(props) {
  const rights = operationAccess(props.permissions);
  if (!rights.update || props.permissions?.pages?.approvals !== true) return props.visible ? <p role="alert">Talepleri görüntüleme yetkiniz bulunmuyor.</p> : null;
  return <Requests key={JSON.stringify([props.session.issuer, props.session.subject, props.permissions])} {...props} rights={rights} />;
}
function Requests({ api, session, rights, visible = true, paused = false, onCacheChanged }) {
  const canReview = rights.approve || rights.reject;
  const view = canReview ? 'REVIEW' : 'MINE';
  const title = canReview ? 'Onay Listeleme/Güncelleme' : 'Onay Listeleme';
  const emptyFilters = { requestId: '', actorName: '', operationType: '', status: '', requestedFrom: '', requestedTo: '' };
  const [filters, setFilters] = useState(emptyFilters);
  const [appliedFilters, setAppliedFilters] = useState(emptyFilters);
  const [sorting, setSorting] = useState({ sortBy: 'requestedAt', direction: 'DESC' });
  const [page, setPage] = useState(0);
  const [revision, refresh] = useState(0);
  const [list, setList] = useState(null);
  const [detail, setDetail] = useState(null);
  const [comment, setComment] = useState('');
  const [notice, setNotice] = useState(null);
  const [busy, setBusy] = useState(false);
  const [uncertain, setUncertain] = useState(null);
  const [now, setNow] = useState(Date.now());
  const live = useRef(true), inFlight = useRef(false);
  const heading = useRef(null);
  useEffect(() => { live.current = true; return () => { live.current = false; }; }, []);
  useEffect(() => { if (!visible || paused) return; const timer = setInterval(() => setNow(Date.now()), 1000); return () => clearInterval(timer); }, [visible, paused]);
  const listKey = JSON.stringify([view, appliedFilters, sorting, page, revision]);
  useEffect(() => {
    if (!visible || paused) return;
    let active = true;
    setList(null);
    const params = new URLSearchParams({ view, page: String(page), size: '25', ...sorting });
    for (const [key, value] of Object.entries(appliedFilters)) if (value.trim()) params.set(key, value.trim());
    api(`/change-requests?${params}`).then(value => {
      if (!active) return;
      if (!Array.isArray(value?.items) || !value.items.every(validSummary)
        || !Number.isSafeInteger(value.totalPages) || !Number.isSafeInteger(value.totalElements)) throw new Error('Talep listesi doğrulanamadı.');
      setList({ key: listKey, value });
    }).catch(error => { if (active) setList({ key: listKey, error: error.message }); });
    return () => { active = false; };
  }, [api, listKey, visible, paused]);
  useEffect(() => { if (visible && !paused && detail) heading.current?.focus({ preventScroll: true }); }, [detail?.request.id, visible, paused]);
  const rows = list?.key === listKey ? list : null;
  const diff = useMemo(() => detail ? jsonDiff(detail.beforeContent, detail.afterContent) : null, [detail]);
  const own = detail && sameOwner(detail.request, session);
  const expired = detail && Date.parse(detail.request.expiresAt) <= now;
  const pending = detail?.request.status === 'PENDING_APPROVAL' && !expired;
  const canApprove = pending && !own && rights.approve && detail.canApprove === true;
  const canReject = pending && !own && rights.reject && detail.canReject === true;
  const canSubmit = own && !expired && detail?.request.status === 'DRAFT' && detail.canSubmit === true;
  const locked = busy || paused || !!uncertain;
  async function run(action) {
    if (inFlight.current || paused || !visible) return;
    inFlight.current = true; setBusy(true); setNotice(null);
    try { await action(); }
    catch (error) { if (live.current) setNotice({ title: 'İşlem tamamlanamadı', message: error.message }); }
    finally { inFlight.current = false; if (live.current) setBusy(false); }
  }
  function open(id) {
    if (uncertain) return;
    run(async () => {
      setDetail(null); setComment('');
      const value = verifiedDetail(await api(`/change-requests/${encodeURIComponent(id)}`), id);
      if (live.current) setDetail(value);
    });
  }
  function showResult(value, kind, recovered = false) {
    setDetail(value); setUncertain(null); setComment(''); refresh(n => n + 1);
    const state = value.request.status;
    setNotice({ type: ['APPROVED', 'PENDING_APPROVAL'].includes(state) ? 'success' : 'info',
      title: recovered ? 'Talep durumu doğrulandı' : kind === 'submit' ? 'Talep onaya gönderildi' : kind === 'approve' ? 'Değişiklik onaylandı' : 'Talep reddedildi',
      message: definitionRequest(value.request) ? (state === 'APPROVED' ? 'Tanım değişiklikleri onaylandı ve uygulandı.' : state === 'PENDING_APPROVAL' ? 'Tanım talebi onay bekliyor. Tanımlar henüz değiştirilmedi.' : 'Talep reddedildi veya sonuçlandı; tanımlara değişiklik uygulanmadı.') : state === 'APPROVED' ? 'Onaylanan içerik ilgili client’ın cache kaydına uygulandı. Mevcut cache süresi korundu.'
        : state === 'PENDING_APPROVAL' ? 'Talep onay bekliyor. Cache henüz değiştirilmedi.'
          : `Talep durumu: ${changeStatuses[state]}. Bu işlem cache içeriğini değiştirmedi.` });
    if (state === 'APPROVED') onCacheChanged?.();
  }
  function decide(kind, retry = false) {
    if (!detail || (!retry && uncertain)) return;
    if (!retry && !(kind === 'submit' ? canSubmit : kind === 'approve' ? canApprove : canReject)) return;
    const intent = retry ? uncertain : { kind, id: detail.request.id, version: detail.request.version, comment: comment.trim() };
    if (!intent || (retry && !intent.checked)) return;
    // Re-check current UI permissions even for an explicit retry; the backend enforces them again.
    if ((intent.kind === 'approve' && !rights.approve) || (intent.kind === 'reject' && !rights.reject)) return;
    if (intent.kind === 'reject' && !intent.comment) {
      setNotice({ title: 'Red gerekçesi gerekli', message: 'Talebi neden reddettiğinizi açıklayın.' }); return;
    }
    run(async () => {
      try {
        const path = intent.kind === 'submit' ? `/previews/${encodeURIComponent(intent.id)}/submit` : `/change-requests/${encodeURIComponent(intent.id)}/${intent.kind}`;
        const body = intent.kind === 'submit' ? undefined : { version: intent.version, comment: intent.comment || null };
        const value = verifiedDetail(await api(path, 'POST', body), intent.id);
        const expected = { submit: 'PENDING_APPROVAL', approve: 'APPROVED', reject: 'REJECTED' }[intent.kind];
        if (value.request.status !== expected) throw Object.assign(new Error('İşlem sonucu doğrulanamadı.'), { uncertain: true });
        if (live.current) showResult(value, intent.kind);
      } catch (error) {
        if (!live.current) return;
        if (error.uncertain) {
          setUncertain({ ...intent, checked: false });
          setNotice({ title: 'İşlem sonucu doğrulanamadı', message: 'İşlem sunucuda gerçekleşmiş olabilir. Yeni bir karar vermeden talep durumunu kontrol edin.' });
        } else {
          setUncertain(null);
          if ([403, 404, 409].includes(error.status)) { setDetail(null); setComment(''); refresh(n => n + 1); }
          setNotice({ title: error.code === 'CACHE_EXPIRED' ? 'Cache süresi dolmuş' : error.status === 409 ? 'Talep değişti' : 'İşlem tamamlanamadı', message: `${error.message}${error.status === 409 && error.code !== 'CACHE_EXPIRED' ? ' Güncel talebi listeden yeniden açın.' : ''}` });
        }
      }
    });
  }
  function recover() {
    if (!uncertain) return;
    run(async () => {
      try {
        const value = verifiedDetail(await api(`/change-requests/${encodeURIComponent(uncertain.id)}`), uncertain.id);
        if (!live.current) return;
        const waiting = uncertain.kind === 'submit' ? 'DRAFT' : 'PENDING_APPROVAL';
        if (value.request.status !== waiting) showResult(value, uncertain.kind, true);
        else {
          setDetail(value); setUncertain({ ...uncertain, checked: true });
          setNotice({ type: 'info', title: 'Talep henüz sonuçlanmamış', message: 'Aynı işlem kimliği ve içerikle yeniden deneyebilirsiniz. Otomatik olarak tekrar gönderilmedi.' });
        }
      } catch (error) {
        if (live.current && [403, 404].includes(error.status)) { setDetail(null); setUncertain(null); refresh(n => n + 1); }
        throw error;
      }
    });
  }
  function applyFilters(event) {
    event.preventDefault();
    if (locked) return;
    if (filters.requestedFrom && filters.requestedTo && filters.requestedFrom > filters.requestedTo) {
      setNotice({ title: 'Tarih aralığını kontrol edin', message: 'Başlangıç tarihi bitiş tarihinden sonra olamaz.' }); return;
    }
    setAppliedFilters({ ...filters }); setPage(0); setDetail(null); setNotice(null); refresh(n => n + 1);
  }
  function sortBy(field) {
    if (locked) return;
    setSorting(current => ({ sortBy: field, direction: current.sortBy === field && current.direction === 'ASC' ? 'DESC' : 'ASC' }));
    setPage(0); setDetail(null);
  }
  const columns = [
    ['id', 'Talep No'], ['actorName', 'Talep Açan Kişi'],
    ['operationType', 'İşlem Tipi'], ['requestedAt', 'Değişiklik Talep Zamanı'],
    ['reason', 'Değişiklik Sebebi'], ['status', 'Durum'],
  ];
  if (!visible) return null;
  return <section className="panel approval-workspace" aria-label="Onaylar" aria-busy={busy || !rows}>
    {notice && <Notice {...notice} onDismiss={uncertain ? undefined : () => setNotice(null)} />}
    <div className="title approval-title"><div><h2>{title}</h2><p className="hint">Değişiklik taleplerini takip edin ve yetkiniz dahilinde değerlendirin.</p></div>
      <button className="secondary" disabled={locked} onClick={() => { refresh(n => n + 1); if (detail) open(detail.request.id); }}>Listeyi yenile</button></div>
    <form className="approval-filters" onSubmit={applyFilters}>
      <div><label htmlFor="request-id">Talep No</label><input id="request-id" maxLength={36} disabled={locked} value={filters.requestId} onChange={e => setFilters(current => ({ ...current, requestId: e.target.value }))} placeholder="Talep numarası" /></div>
      <div><label htmlFor="request-actor">Talep Açan Kişi</label><input id="request-actor" maxLength={255} disabled={locked} value={filters.actorName} onChange={e => setFilters(current => ({ ...current, actorName: e.target.value }))} placeholder="Keycloak kullanıcı adı" /></div>
      <div><label htmlFor="request-operation">İşlem Tipi</label><select id="request-operation" disabled={locked} value={filters.operationType} onChange={e => setFilters(current => ({ ...current, operationType: e.target.value }))}>
        <option value="">Tüm işlemler</option>{Object.entries(operationTypes).map(([key, label]) => <option key={key} value={key}>{label}</option>)}
      </select></div>
      <div><label htmlFor="request-status">Durum</label><select id="request-status" disabled={locked} value={filters.status} onChange={e => setFilters(current => ({ ...current, status: e.target.value }))}>
        <option value="">Tüm durumlar</option>{Object.entries(changeStatuses).filter(([key]) => view === 'MINE' || key !== 'DRAFT').map(([key, label]) => <option key={key} value={key}>{label}</option>)}
      </select></div>
      <div><label htmlFor="request-from">Talep başlangıç zamanı</label><input id="request-from" type="date" min="0001-01-01" max="9999-12-31" disabled={locked} value={filters.requestedFrom} onChange={e => setFilters(current => ({ ...current, requestedFrom: e.target.value }))} /></div>
      <div><label htmlFor="request-to">Talep bitiş zamanı</label><input id="request-to" type="date" min="0001-01-01" max="9999-12-31" disabled={locked} value={filters.requestedTo} onChange={e => setFilters(current => ({ ...current, requestedTo: e.target.value }))} /></div>
      <div className="filter-actions"><button type="submit" disabled={locked}>Filtrele</button><button type="button" className="secondary" disabled={locked} onClick={() => { setFilters(emptyFilters); setAppliedFilters(emptyFilters); setPage(0); setDetail(null); setNotice(null); }}>Temizle</button></div>
    </form>
    {!rows ? <p className="activity" role="status"><span className="activity-spinner" aria-hidden="true" />Talepler yükleniyor…</p>
      : rows.error ? <Notice title="Liste yüklenemedi" message={rows.error}><button className="secondary" disabled={locked} onClick={() => refresh(n => n + 1)}>Tekrar dene</button></Notice>
        : <>
          <div className="request-table-scroll" role="region" aria-label="Onay talep tablosu" tabIndex={0}>
            <table className="request-table">
              <caption className="sr-only">Değişiklik talepleri — kolon başlıklarıyla sıralayabilirsiniz.</caption>
              <thead><tr>{columns.map(([field, label]) => <th key={field} scope="col" aria-sort={sorting.sortBy === field ? (sorting.direction === 'ASC' ? 'ascending' : 'descending') : 'none'}>
                <button type="button" disabled={locked} onClick={() => sortBy(field)} aria-label={`${label} sıralaması`}>
                  {label}<span aria-hidden="true">{sorting.sortBy === field ? (sorting.direction === 'ASC' ? ' ↑' : ' ↓') : ' ↕'}</span>
                </button>
              </th>)}</tr></thead>
              <tbody>{rows.value.items.length ? rows.value.items.map(row => <tr key={row.id} className={detail?.request.id === row.id ? 'is-selected' : undefined}>
                <td><button className="request-id-link" disabled={locked} aria-pressed={detail?.request.id === row.id} aria-label={`Talep ${row.id} detayını aç`} title={row.id} onClick={() => open(row.id)}>{row.id.length > 8 ? `${row.id.slice(0, 8)}…` : row.id}</button></td>
                <td>{row.actorName || 'İsim bilgisi bulunamadı'}</td>
                <td>{operationTypes[row.operationType ?? 'CACHE_CONTENT'] ?? '—'}</td>
                <td><time dateTime={row.submittedAt ?? row.createdAt}>{date(row.submittedAt ?? row.createdAt)}</time></td>
                <td className="request-reason">{row.reason}</td>
                <td><span className={`request-status status-${row.status.toLowerCase()}`}>{changeStatuses[row.status]}</span></td>
              </tr>) : <tr><td colSpan={columns.length}><p role="status" className="empty-requests">Bu filtreye uygun talep bulunamadı.</p></td></tr>}</tbody>
            </table>
          </div>
          <div className="request-pagination"><button className="secondary" disabled={locked || page === 0} onClick={() => { setPage(n => n - 1); setDetail(null); }}>Önceki sayfa</button>
            <span>Sayfa {page + 1} / {Math.max(1, rows.value.totalPages)} · {rows.value.totalElements} talep</span>
            <button className="secondary" disabled={locked || page + 1 >= rows.value.totalPages} onClick={() => { setPage(n => n + 1); setDetail(null); }}>Sonraki sayfa</button></div>
        </>}
    {detail && <section className="panel request-detail" aria-labelledby="request-detail-heading">
      <h2 id="request-detail-heading" tabIndex={-1} ref={heading}>Talep detayı · {definitionRequest(detail.request) ? operationTypes[detail.request.operationType] : `Kayıt #${detail.request.cacheId}`}</h2>
      <p><span className={`request-status status-${detail.request.status.toLowerCase()}`}>{changeStatuses[detail.request.status]}</span> {detail.request.serviceCode} · Talep {detail.request.id}</p>
      <dl className="request-metadata">
        {detail.request.clientCode && <div><dt>Client</dt><dd>{detail.request.clientCode}</dd></div>}<div><dt>Gerekçe</dt><dd>{detail.request.reason}</dd></div><div><dt>Talep sahibi</dt><dd>{detail.request.actorName || 'İsim bilgisi bulunamadı'}</dd></div>
        <div><dt>Gönderim</dt><dd>{date(detail.request.submittedAt)}</dd></div><div><dt>Geçerlilik sonu</dt><dd>{date(detail.request.expiresAt)}</dd></div>
        {detail.request.reviewedAt && <div><dt>Karar zamanı</dt><dd>{date(detail.request.reviewedAt)}</dd></div>}
        {detail.reviewerSubject && <div><dt>Kararı veren</dt><dd>{typeof detail.reviewerUsername === 'string' && detail.reviewerUsername.trim() ? detail.reviewerUsername.trim() : 'Kullanıcı adı bilgisi bulunamadı'}</dd></div>}
        {detail.reviewComment && <div><dt>Karar açıklaması</dt><dd>{detail.reviewComment}</dd></div>}
      </dl>
      {detail.request.legacyApplied && <p className="hint">Bu işlem maker-checker geçişinden önce uygulanmış geçmiş kaydıdır.</p>}
      <p className="diff-legend"><span className="diff-added">+ Eklenen / yeni değer</span><span className="diff-removed">− Kaldırılan / eski değer</span></p>
      <div className="comparison"><div><h3>Önce</h3><DiffContent lines={diff.before} label="Talebin önceki JSON farkları" /></div><div><h3>Sonra</h3><DiffContent lines={diff.after} label="Talebin yeni JSON farkları" /></div></div>
      {own && detail.request.status === 'PENDING_APPROVAL' && <p className="preview-notice">Kendi talebinize karar veremezsiniz. Farklı bir yetkili kullanıcının değerlendirmesi bekleniyor.</p>}
      {expired && ['DRAFT', 'PENDING_APPROVAL'].includes(detail.request.status) && <p role="status">Talebin süresi doldu. Güncel bilgilerle yeni bir talep hazırlayın.</p>}
      {(canApprove || canReject) && <><label htmlFor="review-comment">Karar açıklaması (red için zorunlu)</label><textarea id="review-comment" rows={3} maxLength={1000} disabled={locked} value={comment} onChange={e => setComment(e.target.value)} />
        <p className="hint">{definitionRequest(detail.request) ? "Onaylandığında tanım değişiklikleri uygulanır. Güncel kayıtlar ve ilişkiler yeniden kontrol edilir." : "Onaylanan içerik yalnızca talepteki client’ın cache kaydına yansır. Diğer client’lar etkilenmez. Cache süresi yeniden başlamaz."}</p>
        <div className="decision-actions">{canApprove && <button disabled={locked} onClick={() => decide('approve')}>Değişikliği onayla</button>}
          {canReject && <button className="danger" disabled={locked} onClick={() => decide('reject')}>Talebi reddet</button>}</div></>}
      {canSubmit && <button disabled={locked} onClick={() => decide('submit')}>Talebi onaya gönder</button>}
      {uncertain && <div className="decision-actions"><button className="secondary" disabled={busy || paused} onClick={recover}>Talep durumunu kontrol et</button>
        {uncertain.checked && <button disabled={busy || paused} onClick={() => decide(uncertain.kind, true)}>Aynı işlemi yeniden dene</button>}</div>}
    </section>}
  </section>;
}
