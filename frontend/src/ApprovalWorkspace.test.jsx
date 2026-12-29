import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import ApprovalWorkspace from './ApprovalWorkspace.jsx';
import { operationTypes } from './operationTypes.js';

const session = { subject: 'checker', issuer: 'https://identity.test/realms/cacher' };
const permissions = (approve = true, reject = true) => ({ pages: { cacheOperations: true, aiChat: true, approvals: true }, operations: { read: true, update: true, approve, reject } });
const summary = { id: 'request-1', version: 3, cacheId: 7, serviceCode: 'GIB', status: 'PENDING_APPROVAL',
  actor: 'maker-subject', actorName: 'maker', actorIssuer: session.issuer, reason: 'Faaliyet bilgisi düzeltmesi', createdAt: '2026-10-27T12:00:00Z',
  submittedAt: '2026-10-27T12:10:00Z', expiresAt: '2030-01-01T00:00:00Z', legacyApplied: false };
const detail = { request: summary, beforeContent: '{"old":true}', afterContent: '{"new":"<script>unsafe</script>"}',
  canSubmit: false, canApprove: true, canReject: true, reviewComment: null };
const problem = (status, code) => Object.assign(new Error(code), { status, code });
function deferred() { let resolve; const promise = new Promise(done => { resolve = done; }); return { promise, resolve }; }
function setup({ rights = permissions(), record = detail, user = session } = {}) {
  let current = structuredClone(record);
  const onCacheChanged = vi.fn();
  const backend = async (path, method, body) => {
    if (path.startsWith('/change-requests?')) return { items: [current.request], page: 0, size: 25, totalElements: 1, totalPages: 1 };
    if (path === '/change-requests/request-1') return structuredClone(current);
    if (method === 'POST') {
      const state = path.endsWith('/approve') ? 'APPROVED' : path.endsWith('/reject') ? 'REJECTED' : 'PENDING_APPROVAL';
      current = { ...current, request: { ...current.request, version: current.request.version + 1, status: state, submittedAt: '2026-10-27T12:10:00Z' },
        canApprove: false, canReject: false, canSubmit: false, reviewComment: body?.comment };
      return structuredClone(current);
    }
    throw new Error(`Unexpected ${path}`);
  };
  const api = vi.fn(backend);
  const props = { api, session: user, permissions: rights, visible: true, paused: false, onCacheChanged };
  return { ...render(<ApprovalWorkspace {...props} />), api, backend, props, onCacheChanged };
}
async function open() {
  fireEvent.click(await screen.findByRole('button', { name: /Talep request-1 detayını aç/ }));
  await screen.findByRole('heading', { name: 'Talep detayı · Kayıt #7' });
}
const writes = api => api.mock.calls.filter(([, method]) => method === 'POST');

describe('Maker-checker requests', () => {
  it.each(['APPROVED', 'REJECTED'])('shows the decision username instead of the subject for a %s template request', async status => {
    const reviewerSubject = 'a3a24d10-75c0-4244-96be-3469ce73a177';
    setup({ record: { ...detail, request: { ...summary, status, cacheId: null, operationType: 'RESPONSE_TEMPLATE' },
      reviewerSubject, reviewerUsername: 'onayci', canApprove: false, canReject: false } });
    fireEvent.click(await screen.findByRole('button', { name: 'Talep request-1 detayını aç' }));
    await screen.findByRole('heading', { name: 'Talep detayı · Yanıt Şablonu' });
    expect(screen.getByText('Kararı veren').nextElementSibling).toHaveTextContent('onayci');
    expect(screen.queryByText(reviewerSubject)).not.toBeInTheDocument();
  });
  it.each([null, undefined, '   '])('shows a clear fallback when the decision username is missing (%s)', async reviewerUsername => {
    const reviewerSubject = 'a3a24d10-75c0-4244-96be-3469ce73a177';
    setup({ record: { ...detail, request: { ...summary, status: 'APPROVED' },
      reviewerSubject, reviewerUsername, canApprove: false, canReject: false } });
    await open();
    expect(screen.getByText('Kararı veren').nextElementSibling).toHaveTextContent('Kullanıcı adı bilgisi bulunamadı');
    expect(screen.queryByText(reviewerSubject)).not.toBeInTheDocument();
  });
  it.each(Object.entries(operationTypes).filter(([type]) => type !== 'CACHE_CONTENT'))('shows and approves %s requests without a cache ID', async (operationType, label) => {
    const record = { ...detail, request: { ...summary, cacheId: null, serviceCode: null, operationType },
      beforeContent: 'null', afterContent: '{"code":"NEW","name":"Yeni tanım"}' };
    const { api } = setup({ record });
    await screen.findByRole('cell', { name: label });
    expect(screen.queryByRole('button', { name: 'Servis İsmi sıralaması' })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Talep request-1 detayını aç' }));
    await screen.findByRole('heading', { name: `Talep detayı · ${label}` });
    expect(screen.queryByText(/Cache süresi yeniden başlamaz/)).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Değişikliği onayla' }));
    await screen.findByText('Tanım değişiklikleri onaylandı ve uygulandı.');
    expect(writes(api)).toHaveLength(1);
  });
  it('rejects a definition request without a cache update success message', async () => {
    setup({ record: { ...detail, request: { ...summary, cacheId: null, operationType: 'CACHE_WIZARD' } } });
    fireEvent.click(await screen.findByRole('button', { name: 'Talep request-1 detayını aç' }));
    await screen.findByRole('heading', { name: 'Talep detayı · Wizard' });
    fireEvent.change(screen.getByLabelText('Karar açıklaması (red için zorunlu)'), { target: { value: 'Tanımlar uygun değil.' } });
    fireEvent.click(screen.getByRole('button', { name: 'Talebi reddet' }));
    await screen.findByText('Talep reddedildi veya sonuçlandı; tanımlara değişiklik uygulanmadı.');
  });
  it('shows makers their own requests without reviewer controls or review query', async () => {
    const record = { ...detail, request: { ...summary, actor: session.subject } };
    const { api } = setup({ rights: permissions(false, false), record }); await open();
    expect(api.mock.calls[0][0]).toContain('view=MINE');
    expect(screen.getByRole('heading', { name: 'Onay Listeleme' })).toBeVisible();
    expect(screen.queryByLabelText('Talepler')).not.toBeInTheDocument();
    expect(screen.queryByRole('option', { name: 'İncelenecek talepler' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Değişikliği onayla' })).not.toBeInTheDocument();
    expect(screen.getByText(/Kendi talebinize karar veremezsiniz/)).toBeVisible();
    expect(writes(api)).toHaveLength(0);
  });
  it('shows six sortable columns and optional filters without a client column', async () => {
    const { api } = setup(); await open();
    expect(screen.getByRole('heading', { name: 'Onay Listeleme/Güncelleme' })).toBeVisible();
    expect(screen.getAllByRole('columnheader')).toHaveLength(6);
    expect(screen.queryByText('İstemci Bilgisi')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Talepler')).not.toBeInTheDocument();
    const initial = new URLSearchParams(api.mock.calls[0][0].split('?')[1]);
    expect(initial.get('size')).toBe('25'); expect(initial.has('status')).toBe(false);
    fireEvent.change(screen.getByLabelText('Talep No'), { target: { value: 'request-1' } });
    fireEvent.change(screen.getByLabelText('Talep Açan Kişi'), { target: { value: 'maker' } });
    fireEvent.change(screen.getByLabelText('İşlem Tipi'), { target: { value: 'CLIENT_DEFINITION' } });
    fireEvent.change(screen.getByLabelText('Durum'), { target: { value: 'PENDING_APPROVAL' } });
    fireEvent.click(screen.getByRole('button', { name: 'Filtrele' }));
    await waitFor(() => expect(api.mock.calls.at(-1)[0]).toContain('requestId=request-1&actorName=maker&operationType=CLIENT_DEFINITION&status=PENDING_APPROVAL'));
    await screen.findByRole('button', { name: 'Talep request-1 detayını aç' });
    fireEvent.click(screen.getByRole('button', { name: 'Temizle' }));
    await waitFor(() => expect(new URLSearchParams(api.mock.calls.at(-1)[0].split('?')[1]).has('requestId')).toBe(false));
    expect(screen.getByLabelText('Talep No')).toHaveValue('');
  });
  it('sorts in both directions on the server and resets pagination when sorting changes', async () => {
    const { api, backend } = setup(); await open();
    api.mockImplementation(async (path, method, body) => {
      const result = await backend(path, method, body);
      return path.startsWith('/change-requests?') ? { ...result, totalElements: 26, totalPages: 2 } : result;
    });
    fireEvent.click(screen.getByRole('button', { name: 'Listeyi yenile' }));
    await waitFor(() => expect(screen.getByRole('button', { name: 'Sonraki sayfa' })).toBeEnabled());
    fireEvent.click(screen.getByRole('button', { name: 'Sonraki sayfa' }));
    await waitFor(() => expect(api.mock.calls.at(-1)[0]).toContain('page=1&size=25'));
    await screen.findByRole('button', { name: 'Talep request-1 detayını aç' });
    fireEvent.click(screen.getByRole('button', { name: 'İşlem Tipi sıralaması' }));
    await waitFor(() => expect(api.mock.calls.at(-1)[0]).toContain('page=0&size=25&sortBy=operationType&direction=ASC'));
    await screen.findByRole('button', { name: 'Talep request-1 detayını aç' });
    expect(screen.getByRole('button', { name: 'İşlem Tipi sıralaması' }).closest('th')).toHaveAttribute('aria-sort', 'ascending');
    fireEvent.click(screen.getByRole('button', { name: 'İşlem Tipi sıralaması' }));
    await waitFor(() => expect(api.mock.calls.at(-1)[0]).toContain('sortBy=operationType&direction=DESC'));
    await screen.findByRole('button', { name: 'Talep request-1 detayını aç' });
    expect(screen.getByRole('button', { name: 'İşlem Tipi sıralaması' }).closest('th')).toHaveAttribute('aria-sort', 'descending');
  });
  it('shows the Keycloak username in the table instead of their identity', async () => {
    setup(); await screen.findByRole('button', { name: 'Talep request-1 detayını aç' });
    expect(screen.getByRole('cell', { name: 'maker' })).toBeVisible();
    expect(screen.queryByRole('cell', { name: 'maker-subject' })).not.toBeInTheDocument();
  });
  it('does not display an unresolved identity as a name', async () => {
    setup({ record: { ...detail, request: { ...summary, actorName: null } } });
    expect(await screen.findByRole('cell', { name: 'İsim bilgisi bulunamadı' })).toBeVisible();
    expect(screen.queryByRole('cell', { name: 'maker-subject' })).not.toBeInTheDocument();
  });
  it('sends optional date bounds and clears them with the other filters', async () => {
    const { api } = setup(); await open();
    fireEvent.change(screen.getByLabelText('Talep başlangıç zamanı'), { target: { value: '2026-10-26' } });
    fireEvent.change(screen.getByLabelText('Talep bitiş zamanı'), { target: { value: '2026-10-27' } });
    fireEvent.click(screen.getByRole('button', { name: 'Filtrele' }));
    await waitFor(() => expect(api.mock.calls.at(-1)[0]).toContain('requestedFrom=2026-10-26&requestedTo=2026-10-27'));
    await screen.findByRole('button', { name: 'Talep request-1 detayını aç' });
    fireEvent.click(screen.getByRole('button', { name: 'Temizle' }));
    await waitFor(() => expect(api.mock.calls.at(-1)[0]).not.toContain('requestedFrom='));
    expect(screen.getByLabelText('Talep başlangıç zamanı')).toHaveValue('');
    expect(screen.getByLabelText('Talep bitiş zamanı')).toHaveValue('');
  });
  it('rejects reversed dates without fetching a new list', async () => {
    const { api } = setup(); await open(); const before=api.mock.calls.length;
    fireEvent.change(screen.getByLabelText('Talep başlangıç zamanı'), { target: { value: '2026-10-28' } });
    fireEvent.change(screen.getByLabelText('Talep bitiş zamanı'), { target: { value: '2026-10-27' } });
    fireEvent.click(screen.getByRole('button', { name: 'Filtrele' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Başlangıç tarihi bitiş tarihinden sonra olamaz');
    expect(api).toHaveBeenCalledTimes(before);
  });
  it('denies direct access without update and does not fetch data', () => {
    const rights = permissions(); rights.operations.update = false;
    const { api } = setup({ rights });
    expect(screen.getByRole('alert')).toHaveTextContent('görüntüleme yetkiniz bulunmuyor'); expect(api).not.toHaveBeenCalled();
  });
  it('does not let a checker approve or reject their own request even if server flags are true', async () => {
    setup({ record: { ...detail, request: { ...summary, actor: session.subject } } }); await open();
    expect(screen.queryByRole('button', { name: 'Değişikliği onayla' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Talebi reddet' })).not.toBeInTheDocument();
  });
  it('uses issuer and subject together for ownership', async () => {
    setup({ record: { ...detail, request: { ...summary, actor: session.subject, actorIssuer: 'https://other.test' } } }); await open();
    expect(screen.getByRole('button', { name: 'Değişikliği onayla' })).toBeEnabled();
  });
  it('allows only approve with approve permission, sending request version and no replacement content', async () => {
    const { api, onCacheChanged } = setup({ rights: permissions(true, false) }); await open();
    expect(screen.queryByRole('button', { name: 'Talebi reddet' })).not.toBeInTheDocument();
    expect(screen.getByLabelText('Talebin yeni JSON farkları').querySelector('script')).toBeNull();
    expect(screen.getByLabelText('Talebin yeni JSON farkları').querySelector('.diff-added')).toHaveTextContent('<script>unsafe</script>');
    fireEvent.change(screen.getByLabelText('Karar açıklaması (red için zorunlu)'), { target: { value: ' İncelendi ' } });
    const button = screen.getByRole('button', { name: 'Değişikliği onayla' }); fireEvent.click(button); fireEvent.click(button);
    await screen.findByText('Değişiklik onaylandı');
    expect(writes(api)).toEqual([['/change-requests/request-1/approve', 'POST', { version: 3, comment: 'İncelendi' }]]);
    expect(onCacheChanged).toHaveBeenCalledOnce();
    expect(screen.queryByRole('button', { name: 'Değişikliği onayla' })).not.toBeInTheDocument();
  });
  it('requires a rejection reason and supports reject-only reviewers', async () => {
    const { api, onCacheChanged } = setup({ rights: permissions(false, true) }); await open();
    expect(screen.queryByRole('button', { name: 'Değişikliği onayla' })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Talebi reddet' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Red gerekçesi gerekli'); expect(writes(api)).toHaveLength(0);
    fireEvent.change(screen.getByLabelText('Karar açıklaması (red için zorunlu)'), { target: { value: 'Eksik bilgi' } });
    fireEvent.click(screen.getByRole('button', { name: 'Talebi reddet' })); await screen.findByText('Talep reddedildi');
    expect(writes(api)[0][2]).toEqual({ version: 3, comment: 'Eksik bilgi' }); expect(onCacheChanged).not.toHaveBeenCalled();
  });
  it('submits an owned draft without writing the cache', async () => {
    const record = { ...detail, canSubmit: true, request: { ...summary, actor: session.subject, status: 'DRAFT', submittedAt: null } };
    const { api, onCacheChanged } = setup({ record, rights: permissions(false, false) }); await open();
    fireEvent.click(screen.getByRole('button', { name: 'Talebi onaya gönder' })); await screen.findByText('Talep onaya gönderildi');
    expect(writes(api)[0]).toEqual(['/previews/request-1/submit', 'POST', undefined]); expect(onCacheChanged).not.toHaveBeenCalled();
  });
  it.each(['APPROVED', 'REJECTED', 'STALE', 'EXPIRED'])('does not expose decisions for terminal status %s', async status => {
    setup({ record: { ...detail, request: { ...summary, status } } }); await open();
    expect(screen.queryByRole('button', { name: 'Değişikliği onayla' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Talebi reddet' })).not.toBeInTheDocument();
  });
  it('hides decisions for an expired pending request', async () => {
    setup({ record: { ...detail, request: { ...summary, expiresAt: '2020-01-01' } } }); await open();
    expect(screen.queryByRole('button', { name: 'Değişikliği onayla' })).not.toBeInTheDocument();
    expect(screen.getByText(/Talebin süresi doldu/)).toBeVisible();
  });
  it('clears stale details on a version conflict, without retrying the write', async () => {
    const { api, backend } = setup(); await open();
    api.mockImplementation((path, method, body) => { if (method === 'POST') throw problem(409, 'CHANGE_VERSION_CONFLICT'); return backend(path, method, body); });
    fireEvent.click(screen.getByRole('button', { name: 'Değişikliği onayla' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Talep değişti');
    expect(screen.queryByLabelText('Talebin yeni JSON farkları')).not.toBeInTheDocument(); expect(writes(api)).toHaveLength(1);
  });
  it('recovers a committed decision by reading its state, without resending', async () => {
    const { api, backend, onCacheChanged } = setup(); await open();
    api.mockImplementation(async (path, method, body) => { const value = await backend(path, method, body); if (method === 'POST') throw Object.assign(new Error('Lost response'), { uncertain: true }); return value; });
    fireEvent.click(screen.getByRole('button', { name: 'Değişikliği onayla' })); await screen.findByText('İşlem sonucu doğrulanamadı');
    expect(screen.getByRole('button', { name: 'Talebi reddet' })).toBeDisabled(); expect(writes(api)).toHaveLength(1);
    fireEvent.click(screen.getByRole('button', { name: 'Talep durumunu kontrol et' })); await screen.findByText('Talep durumu doğrulandı');
    expect(writes(api)).toHaveLength(1); expect(onCacheChanged).toHaveBeenCalledOnce();
  });
  it('requires an explicit retry with the same intent after an uncertain pending decision', async () => {
    const { api, backend } = setup(); await open(); let first = true;
    api.mockImplementation((path, method, body) => { if (method === 'POST' && first) { first = false; throw Object.assign(new Error('offline'), { uncertain: true }); } return backend(path, method, body); });
    fireEvent.change(screen.getByLabelText('Karar açıklaması (red için zorunlu)'), { target: { value: 'Uygun' } });
    fireEvent.click(screen.getByRole('button', { name: 'Değişikliği onayla' })); await screen.findByText('İşlem sonucu doğrulanamadı');
    expect(screen.queryByRole('button', { name: 'Aynı işlemi yeniden dene' })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Talep durumunu kontrol et' })); await screen.findByText('Talep henüz sonuçlanmamış');
    expect(writes(api)).toHaveLength(1);
    fireEvent.click(screen.getByRole('button', { name: 'Aynı işlemi yeniden dene' })); await screen.findByText('Değişiklik onaylandı');
    expect(writes(api)).toHaveLength(2); expect(writes(api)[0]).toEqual(writes(api)[1]);
  });
  it('treats a malformed decision response as uncertain rather than successful', async () => {
    const { api, backend } = setup(); await open();
    api.mockImplementation((path, method, body) => method === 'POST' ? {} : backend(path, method, body));
    fireEvent.click(screen.getByRole('button', { name: 'Değişikliği onayla' })); await screen.findByText('İşlem sonucu doğrulanamadı');
    expect(screen.queryByText('Değişiklik onaylandı')).not.toBeInTheDocument();
  });
  it('discards late detail responses when permissions are revoked', async () => {
    const { api, backend, props, rerender } = setup(); const delayed = deferred();
    api.mockImplementation((path, method, body) => path === '/change-requests/request-1' ? delayed.promise : backend(path, method, body));
    fireEvent.click(await screen.findByRole('button', { name: /Talep request-1 detayını aç/ }));
    await waitFor(() => expect(api).toHaveBeenCalledWith('/change-requests/request-1'));
    const rights = permissions(); rights.operations.update = false; rerender(<ApprovalWorkspace {...props} permissions={rights} />);
    await act(async () => delayed.resolve(detail));
    expect(screen.queryByLabelText('Talebin yeni JSON farkları')).not.toBeInTheDocument(); expect(writes(api)).toHaveLength(0);
  });
  it('uses server pagination and status filters, ignoring late list results', async () => {
    const { api, backend } = setup(); await screen.findByRole('button', { name: /Talep request-1 detayını aç/ });
    const delayed = deferred();
    api.mockImplementation((path, method, body) => path.includes('status=REJECTED') ? delayed.promise : backend(path, method, body));
    fireEvent.change(screen.getByLabelText('Durum'), { target: { value: 'REJECTED' } });
    fireEvent.click(screen.getByRole('button', { name: 'Filtrele' }));
    fireEvent.change(screen.getByLabelText('Durum'), { target: { value: 'APPROVED' } });
    fireEvent.click(screen.getByRole('button', { name: 'Filtrele' }));
    await screen.findByRole('button', { name: /Talep request-1 detayını aç/ });
    await act(async () => delayed.resolve({ items: [], totalElements: 0, totalPages: 0 }));
    expect(screen.getByRole('button', { name: /Talep request-1 detayını aç/ })).toBeVisible();
    expect(api.mock.calls.some(([path]) => path.includes('view=REVIEW&page=0&size=25&sortBy=requestedAt&direction=DESC&status=APPROVED'))).toBe(true);
  });
});
