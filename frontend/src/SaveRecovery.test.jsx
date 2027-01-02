import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import CacheWorkspace from './CacheWorkspace.jsx';

const permissions = { pages: { cacheOperations: true, aiChat: true, approvals: true }, operations: { read: true, update: true, approve: false, reject: false } };
const problem = code => Object.assign(new Error(code), { code, status: 409 });
function setup() {
  let record = { id: 7, version: 1, clientCode: 'ERP', serviceUsageId: 11, serviceCode: 'GIB', content: '{"old":true}' }, preview;
  const backend = async (path, method, body) => {
    if (path === '/conversations') return { id: '11111111-1111-4111-8111-111111111111', domain: 'CACHE' };
    if (path === '/chat') return { message: 'Bulundu.', records: [record] };
    if (path === '/cache/7') return record;
    if (path === '/previews') { preview = { id: `preview-${record.version}`, cacheId: 7, beforeContent: record.content, afterContent: body.response, reason: body.reason, expiresAt: '2030-01-01' }; return preview; }
    if (path.endsWith('/submit')) {
      return { request: { id: preview.id, cacheId: 7, status: 'PENDING_APPROVAL', submittedAt: '2026-10-25T12:00:00Z' } };
    }
    throw new Error('Unexpected request');
  };
  const api = vi.fn(backend);
  render(<CacheWorkspace api={api} session={{ username: 'editor' }} domain="CACHE" permissions={permissions} />);
  return { api, backend, change: value => { record = { ...record, ...value }; } };
}
async function edit() {
  fireEvent.change(screen.getByLabelText('Agent’a mesajınız'), { target: { value: 'bul' } });
  fireEvent.click(screen.getByRole('button', { name: 'Gönder' }));
  fireEvent.click(await screen.findByRole('button', { name: /Kayıt #7/ }));
  fireEvent.change(await screen.findByLabelText('Yeni response (JSON)'), { target: { value: '{"mine":true}' } });
  fireEvent.change(screen.getByLabelText('Değişiklik gerekçesi'), { target: { value: 'Düzeltme' } });
}
async function confirm() {
  fireEvent.click(screen.getByRole('button', { name: 'Değişikliği önizle' }));
  fireEvent.click(await screen.findByRole('button', { name: 'Onaya gönder' }));
}
describe('Save recovery UX', () => {
  it('reports an uncertain save and retries the exact same preview only on explicit action', async () => {
    const { api, backend } = setup(); await edit(); let first = true;
    api.mockImplementation((path, method, body) => {
      if (path.endsWith('/submit') && first) { first = false; throw Object.assign(new Error('offline'), { uncertain: true }); }
      return backend(path, method, body);
    });
    await confirm();
    const notice = await screen.findByRole('alert'); expect(notice).toHaveTextContent('Gönderim sonucu doğrulanamadı'); expect(notice).toHaveFocus();
    expect(screen.queryByText('Talep onaya gönderildi')).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: '← Düzenlemeye dön' })).toBeDisabled();
    expect(api.mock.calls.filter(([path]) => path.endsWith('/submit'))).toHaveLength(1);
    fireEvent.click(screen.getByRole('button', { name: 'Gönderimi yeniden dene' })); await screen.findByText('Talep onaya gönderildi');
    expect(api.mock.calls.filter(([path]) => path.endsWith('/submit')).map(([path]) => path)).toEqual(['/previews/preview-1/submit', '/previews/preview-1/submit']);
    expect(api.mock.calls.filter(([path]) => path === '/previews')).toHaveLength(1);
  });
  it('does not show success for an invalid confirmation payload', async () => {
    const { api, backend } = setup(); await edit();
    api.mockImplementation((path, method, body) => path.endsWith('/submit') ? {} : backend(path, method, body));
    await confirm(); expect(await screen.findByRole('alert')).toHaveTextContent('Gönderim sonucu doğrulanamadı');
    expect(screen.queryByText('Talep onaya gönderildi')).not.toBeInTheDocument();
  });
  it.each(['CHANGE_EXPIRED', 'CHANGE_NOT_FOUND'])('returns to the editor without losing the draft on %s', async code => {
    const { api, backend } = setup(); await edit();
    api.mockImplementation((path, method, body) => { if (path.endsWith('/submit')) throw problem(code); return backend(path, method, body); });
    await confirm(); await screen.findByText('Önizlemeyi yeniden hazırlayın');
    expect(screen.getByLabelText('Yeni response (JSON)')).toHaveValue('{"mine":true}');
    expect(screen.getByLabelText('Değişiklik gerekçesi')).toHaveValue('Düzeltme');
    expect(screen.queryByRole('button', { name: 'Onaya gönder' })).not.toBeInTheDocument();
  });
  it.each(['preview', 'submit'])('locks an expired cache at %s, preserving the draft without a reload loop', async stage => {
    const { api, backend } = setup(); await edit();
    api.mockImplementation((path, method, body) => {
      if (stage === 'preview' ? path === '/previews' : path.endsWith('/submit')) throw problem('CACHE_EXPIRED');
      return backend(path, method, body);
    });
    fireEvent.click(screen.getByRole('button', { name: 'Değişikliği önizle' }));
    if (stage === 'submit') fireEvent.click(await screen.findByRole('button', { name: 'Onaya gönder' }));
    await screen.findByText('Cache süresi dolmuş');
    expect(screen.getByLabelText('Yeni response (JSON)')).toHaveValue('{"mine":true}');
    expect(screen.getByLabelText('Yeni response (JSON)')).toBeDisabled();
    expect(screen.getByLabelText('Değişiklik gerekçesi')).toHaveValue('Düzeltme');
    expect(screen.getByRole('button', { name: 'Değişikliği önizle' })).toBeDisabled();
    expect(screen.queryByRole('button', { name: 'Güncel kaydı yükle' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Onaya gönder' })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '← Sohbete dön' }));
    expect(screen.getByLabelText('Agent’a mesajınız')).toBeEnabled();
  });
  it.each(['preview', 'confirm'])('reloads the latest version after a %s conflict while preserving the user draft', async stage => {
    const { api, backend, change } = setup(); await edit(); let fail = true;
    api.mockImplementation((path, method, body) => {
      if (fail && (stage === 'preview' ? path === '/previews' : path.endsWith('/submit'))) throw problem('CACHE_CHANGED');
      return backend(path, method, body);
    });
    fireEvent.click(screen.getByRole('button', { name: 'Değişikliği önizle' }));
    if (stage === 'confirm') fireEvent.click(await screen.findByRole('button', { name: 'Onaya gönder' }));
    await screen.findByText('Güncel kaydı kontrol edin');
    expect(screen.getByLabelText('Yeni response (JSON)')).toHaveValue('{"mine":true}'); expect(screen.getByRole('button', { name: 'Değişikliği önizle' })).toBeDisabled();
    change({ version: 3, content: '{"other":true}' }); fail = false;
    fireEvent.click(screen.getByRole('button', { name: 'Güncel kaydı yükle' })); await screen.findByText('Güncel kayıt yüklendi');
    expect(screen.getByLabelText('Mevcut response')).toHaveValue(JSON.stringify({ other: true }, null, 2));
    expect(screen.getByLabelText('Yeni response (JSON)')).toHaveValue('{"mine":true}'); expect(screen.getByLabelText('Değişiklik gerekçesi')).toHaveValue('Düzeltme');
    fireEvent.click(screen.getByRole('button', { name: 'Değişikliği önizle' })); await screen.findByRole('button', { name: 'Onaya gönder' });
    expect(api.mock.calls.filter(([path]) => path === '/previews').at(-1)[2].version).toBe(3);
  });
  it('lets the user return to search when a record no longer exists', async () => {
    const { api, backend } = setup(); await edit();
    api.mockImplementation((path, method, body) => { if (path === '/previews') throw problem('CACHE_NOT_FOUND'); return backend(path, method, body); });
    fireEvent.click(screen.getByRole('button', { name: 'Değişikliği önizle' })); await screen.findByText('Güncel kaydı kontrol edin');
    fireEvent.click(screen.getByRole('button', { name: '← Sohbete dön' }));
    expect(screen.getByLabelText('Agent’a mesajınız')).toBeEnabled();
  });
  it('recovers a response lost after commit without issuing a new preview', async () => {
    const { api, backend } = setup(); await edit(); let applied;
    api.mockImplementation(async (path, method, body) => {
      if (!path.endsWith('/submit')) return backend(path, method, body);
      if (applied) return applied;
      applied = await backend(path, method, body);
      throw Object.assign(new Error('response lost after commit'), { uncertain: true });
    });
    await confirm(); await screen.findByText('Gönderim sonucu doğrulanamadı');
    fireEvent.click(screen.getByRole('button', { name: 'Gönderimi yeniden dene' }));
    await screen.findByText('Talep onaya gönderildi');
    expect(screen.getByRole('heading', { name: 'Düzenle' })).toBeVisible();
    expect(JSON.parse(screen.getByLabelText('Mevcut response').value)).toEqual({ old: true });
    expect(api.mock.calls.filter(([path]) => path === '/previews')).toHaveLength(1);
  });

  it('releases uncertain submission when the server reports the cache is stale', async () => {
    const { api, backend } = setup(); await edit(); let first = true;
    api.mockImplementation((path, method, body) => {
      if (path.endsWith('/submit')) { if (first) { first = false; throw Object.assign(new Error('offline'), { uncertain: true }); } throw problem('CHANGE_STALE'); }
      return backend(path, method, body);
    });
    await confirm(); await screen.findByText('Gönderim sonucu doğrulanamadı');
    fireEvent.click(screen.getByRole('button', { name: 'Gönderimi yeniden dene' })); await screen.findByText('Güncel kaydı kontrol edin');
    expect(screen.getByLabelText('Yeni response (JSON)')).toHaveValue('{"mine":true}');
    expect(screen.getByRole('button', { name: 'Güncel kaydı yükle' })).toBeEnabled();
  });

});
