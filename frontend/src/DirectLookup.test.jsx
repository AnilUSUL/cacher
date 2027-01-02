import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import CacheWorkspace from './CacheWorkspace.jsx';

const permissions = (update = false) => ({ pages: { cacheOperations: true, aiChat: true, approvals: update }, operations: { read: true, update, approve: false, reject: false } });
const record = { id: 7, version: 1, clientCode: 'ERP', serviceUsageId: 11, serviceCode: 'GIB', content: '{"ad":"Ali"}', ttlSeconds: 3600 };
function setup(rights = permissions()) {
  
  const api = vi.fn(async path => {
    if (path === '/client-codes') return ['ERP', 'CRM'];
    if (path === '/services') return ['GIB', 'MERSIS'];
    if (path === '/cache/search') return record;
    if (path === '/previews') return { id: 'p1', cacheId: 7, beforeContent: record.content, afterContent: '{"ad":"Veli"}', reason: 'Düzeltme', expiresAt: '2030-01-01' };
    if (path === '/previews/p1/submit') return { request: { id: 'p1', cacheId: 7, status: 'PENDING_APPROVAL', submittedAt: '2026-10-27T10:00:00Z' } };
    if (path === '/cache/7') return record;
    throw new Error(`Unexpected API ${path}`);
  });
  const props = { session: { username: 'user' }, domain: 'OPERATIONS', searchMode: 'direct', permissions: rights, api };
  return { ...render(<CacheWorkspace {...props} />), props, api };
}
async function search(content = '{ "kimlikNo": "12300098706", "kimlikTipi": 6 }') {
  await screen.findByRole('option', { name: 'GIB' });
  fireEvent.change(screen.getByLabelText('Client', { exact: true }), { target: { value: 'ERP' } });
  fireEvent.change(screen.getByLabelText('Servis'), { target: { value: 'GIB' } });
  fireEvent.change(screen.getByLabelText('Request body (JSON)'), { target: { value: content } });
  fireEvent.click(screen.getByRole('button', { name: 'Kaydı sorgula' }));
}

describe('Direct request body lookup', () => {
  it('requires an explicit client and rejects a response belonging to another client', async () => {
    const { api } = setup();
    await screen.findByRole('option', { name: 'GIB' });
    fireEvent.change(screen.getByLabelText('Servis'), { target: { value: 'GIB' } });
    fireEvent.change(screen.getByLabelText('Request body (JSON)'), { target: { value: '{}' } });
    expect(screen.getByRole('button', { name: 'Kaydı sorgula' })).toBeDisabled();
    expect(api.mock.calls.some(([path]) => path === '/cache/search')).toBe(false);
    api.mockResolvedValueOnce({ ...record, clientCode: 'CRM', serviceUsageId: 12 });
    fireEvent.change(screen.getByLabelText('Client', { exact: true }), { target: { value: 'ERP' } });
    fireEvent.click(screen.getByRole('button', { name: 'Kaydı sorgula' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Arama sonucu doğrulanamadı');
    expect(screen.queryByLabelText('Mevcut response')).not.toBeInTheDocument();
  });
  it('keeps identical service/request lookups separate for ERP and CRM', async () => {
    const { api } = setup();
    api.mockImplementation(async (path, method, body) => {
      if (path === '/client-codes') return ['ERP', 'CRM'];
      if (path === '/services') return ['GIB'];
      if (path === '/cache/search') return { ...record, id: body.clientCode === 'ERP' ? 7 : 8,
        clientCode: body.clientCode, serviceUsageId: body.clientCode === 'ERP' ? 11 : 12, content: JSON.stringify({ client: body.clientCode }) };
      throw new Error(path);
    });
    await search('{}');
    expect(JSON.parse((await screen.findByLabelText('Mevcut response')).value)).toEqual({ client: 'ERP' });
    fireEvent.click(screen.getByRole('button', { name: 'Arama' }));
    await screen.findByRole('option', { name: 'CRM' });
    fireEvent.change(screen.getByLabelText('Client', { exact: true }), { target: { value: 'CRM' } });
    fireEvent.click(screen.getByRole('button', { name: 'Kaydı sorgula' }));
    expect(JSON.parse((await screen.findByLabelText('Mevcut response')).value)).toEqual({ client: 'CRM' });
    expect(api.mock.calls.filter(([path]) => path === '/cache/search').map(([, , body]) => body.clientCode)).toEqual(['ERP', 'CRM']);
  });

  it.each([false, true])('shows the permission-based steps before and after lookup (update: %s)', async update => {
    setup(permissions(update));
    const steps = within(screen.getByRole('navigation', { name: 'İşlem adımları' }));
    const titles = update ? ['Arama', 'Düzenle', 'Karşılaştır ve Gönder'] : ['Arama', 'Görüntüleme'];
    expect(steps.getAllByRole('button').map(button => button.querySelector('strong').textContent)).toEqual(titles);
    expect(steps.getByRole('button', { name: titles[1] })).toBeDisabled();
    if (update) expect(steps.getByRole('button', { name: titles[2] })).toBeDisabled();
    expect(screen.queryByText('Request body ile kaydı sorgulayın. Görüntüleme ve güncelleme, yetkilerinize göre açılır.')).not.toBeInTheDocument();
    await search();
    await screen.findByLabelText('Mevcut response');
    expect(steps.getAllByRole('button').map(button => button.querySelector('strong').textContent)).toEqual(titles);
    expect(steps.getByRole('button', { name: titles[1] })).toBeEnabled();
    if (update) expect(steps.getByRole('button', { name: titles[2] })).toBeDisabled();
  });
  it('sends the complete request and opens a read-only response without chat or a second lookup', async () => {
    const { api } = setup(); await search();
    expect(JSON.parse((await screen.findByLabelText('Mevcut response')).value)).toEqual({ ad: 'Ali' });
    expect(api).toHaveBeenCalledWith('/cache/search', 'POST', { clientCode: 'ERP', serviceCode: 'GIB', requestContent: '{ "kimlikNo": "12300098706", "kimlikTipi": 6 }' });
    expect(screen.queryByLabelText('Yeni response (JSON)')).not.toBeInTheDocument();
    expect(api.mock.calls.map(([path]) => path)).toEqual(['/client-codes', '/services', '/cache/search']);
    fireEvent.click(screen.getByRole('button', { name: 'Arama' }));
    expect(screen.getByLabelText('Request body (JSON)')).toHaveValue('{ "kimlikNo": "12300098706", "kimlikTipi": 6 }');
  });
  it('blocks editing an already expired result without issuing a preview', async () => {
    const { api } = setup(permissions(true));
    await screen.findByRole('option', { name: 'GIB' });
  fireEvent.change(screen.getByLabelText('Client', { exact: true }), { target: { value: 'ERP' } });
    api.mockResolvedValueOnce({ ...record, expired: true });
    await search();
    expect(await screen.findByLabelText('Yeni response (JSON)')).toBeDisabled();
    expect(screen.getByLabelText('Değişiklik gerekçesi')).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Değişikliği önizle' })).toBeDisabled();
    expect(screen.getByRole('alert')).toHaveTextContent('geçerlilik süresi dolmuş');
    expect(JSON.parse(screen.getByLabelText('Mevcut response').value)).toEqual({ ad: 'Ali' });
    expect(api.mock.calls.filter(([path]) => path === '/previews')).toHaveLength(0);
  });
  it.each([false, true])('resets the entire direct workflow only after confirmed submission (retry: %s)', async retry => {
    const { api } = setup(permissions(true)); await search();
    fireEvent.change(await screen.findByLabelText('Yeni response (JSON)'), { target: { value: '{"ad":"Veli"}' } });
    fireEvent.change(screen.getByLabelText('Değişiklik gerekçesi'), { target: { value: 'Düzeltme' } });
    fireEvent.click(screen.getByRole('button', { name: 'Değişikliği önizle' }));
    const submit = await screen.findByRole('button', { name: 'Onaya gönder' });
    if (retry) api.mockRejectedValueOnce(Object.assign(new Error('Response lost'), { uncertain: true }));
    fireEvent.click(submit);
    if (retry) {
      await screen.findByText('Gönderim sonucu doğrulanamadı');
      expect(screen.queryByLabelText('Request body (JSON)')).not.toBeInTheDocument();
      expect(screen.getByRole('button', { name: 'Arama' })).toBeDisabled();
      fireEvent.click(screen.getByRole('button', { name: 'Gönderimi yeniden dene' }));
    }
    await screen.findByText('Talep onaya gönderildi');
    expect(screen.getByRole('button', { name: 'Arama' })).toHaveAttribute('aria-current', 'step');
    expect(screen.getByLabelText('Servis')).toHaveValue('');
    expect(screen.getByLabelText('Request body (JSON)')).toHaveValue('');
    expect(screen.getByRole('button', { name: 'Düzenle' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Karşılaştır ve Gönder' })).toBeDisabled();
    expect(screen.queryByLabelText('Mevcut response')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Yeni response (JSON)')).not.toBeInTheDocument();
    expect(api.mock.calls.filter(([path]) => path === '/cache/search')).toHaveLength(1);
    expect(api.mock.calls.filter(([path]) => path === '/previews')).toHaveLength(1);
    expect(api.mock.calls.filter(([path]) => path.endsWith('/submit')).map(([path]) => path)).toEqual(retry ? ['/previews/p1/submit', '/previews/p1/submit'] : ['/previews/p1/submit']);
    await search();
    expect(JSON.parse((await screen.findByLabelText('Yeni response (JSON)')).value)).toEqual({ ad: 'Ali' });
    expect(screen.getByLabelText('Değişiklik gerekçesi')).toHaveValue('');
    expect(api.mock.calls.filter(([path]) => path === '/cache/search')).toHaveLength(2);
  });
  it('preserves the query and draft when submission fails', async () => {
    const { api } = setup(permissions(true)); await search();
    fireEvent.change(await screen.findByLabelText('Yeni response (JSON)'), { target: { value: '{"ad":"Veli"}' } });
    fireEvent.change(screen.getByLabelText('Değişiklik gerekçesi'), { target: { value: 'Düzeltme' } });
    fireEvent.click(screen.getByRole('button', { name: 'Değişikliği önizle' }));
    const submit = await screen.findByRole('button', { name: 'Onaya gönder' });
    api.mockRejectedValueOnce(new Error('Talep gönderilemedi'));
    fireEvent.click(submit);
    await screen.findByText('Talep gönderilemedi');
    expect(screen.queryByText('Talep onaya gönderildi')).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Düzenle' }));
    expect(screen.getByLabelText('Yeni response (JSON)')).toHaveValue('{"ad":"Veli"}');
    expect(screen.getByLabelText('Değişiklik gerekçesi')).toHaveValue('Düzeltme');
    fireEvent.click(screen.getByRole('button', { name: 'Arama' }));
    await screen.findByRole('option', { name: 'GIB' });
  fireEvent.change(screen.getByLabelText('Client', { exact: true }), { target: { value: 'ERP' } });
    expect(screen.getByLabelText('Servis')).toHaveValue('GIB');
    expect(screen.getByLabelText('Request body (JSON)')).toHaveValue('{ "kimlikNo": "12300098706", "kimlikTipi": 6 }');
  });
  it('keeps every service read-only without the common update permission', async () => {
    const rights = permissions(true); rights.operations.update = false;
    setup(rights); await search(); await screen.findByLabelText('Mevcut response');
    expect(screen.queryByLabelText('Yeni response (JSON)')).not.toBeInTheDocument();
  });
  it.each(['{broken', 'null', '{} {}'])('rejects invalid JSON before requesting a record: %s', async body => {
    const { api } = setup(); await search(body);
    expect(await screen.findByRole('alert')).toHaveTextContent('geçerli, null olmayan bir JSON');
    expect(api.mock.calls.filter(([path]) => path === '/cache/search')).toHaveLength(0);
  });
  it('removes the previous result when a new query has no linked cache', async () => {
    const { api } = setup(); await search(); await screen.findByLabelText('Mevcut response');
    fireEvent.click(screen.getByRole('button', { name: 'Arama' }));
    await waitFor(() => expect(screen.getByRole('button', { name: 'Kaydı sorgula' })).toBeEnabled());
    api.mockRejectedValueOnce(new Error('En güncel istek kaydına bağlı cache bulunamadı veya temizlenmiş.'));
    fireEvent.click(screen.getByRole('button', { name: 'Kaydı sorgula' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('cache bulunamadı');
    expect(screen.queryByLabelText('Mevcut response')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Seçili kaydı görüntüle' })).not.toBeInTheDocument();
  });
  it('discards an in-flight result after the service permission is revoked', async () => {
    const { api, props, rerender } = setup(); let resolve;
    const pending = new Promise(done => { resolve = done; });
    await screen.findByRole('option', { name: 'GIB' });
  fireEvent.change(screen.getByLabelText('Client', { exact: true }), { target: { value: 'ERP' } });
    api.mockImplementationOnce(() => pending);
    await search(); await waitFor(() => expect(api).toHaveBeenCalledWith('/cache/search', 'POST', expect.anything()));
    const rights = permissions(); rights.pages.cacheOperations = false;
    rerender(<CacheWorkspace {...props} permissions={rights} />);
    await act(async () => resolve(record));
    expect(screen.queryByLabelText('Mevcut response')).not.toBeInTheDocument();
    expect(screen.queryByRole('option', { name: 'GIB' })).not.toBeInTheDocument();
  });
  it('supports a newly registered service without a hardcoded domain mapping', async () => {
    const api = vi.fn(async path => path === '/client-codes' ? ['ERP', 'CRM'] : path === '/services' ? ['GIB', 'NEW_SERVICE'] : { ...record, serviceCode: 'NEW_SERVICE' });
    render(<CacheWorkspace session={{ username: 'maker' }} domain="OPERATIONS" searchMode="direct" permissions={permissions(true)} api={api} />);
    await screen.findByRole('option', { name: 'NEW_SERVICE' });
    fireEvent.change(screen.getByLabelText('Client', { exact: true }), { target: { value: 'ERP' } });
    fireEvent.change(screen.getByLabelText('Servis'), { target: { value: 'NEW_SERVICE' } });
    fireEvent.change(screen.getByLabelText('Request body (JSON)'), { target: { value: '{"id":1}' } });
    fireEvent.click(screen.getByRole('button', { name: 'Kaydı sorgula' }));
    expect(await screen.findByLabelText('Yeni response (JSON)')).toBeEnabled();
    expect(api).toHaveBeenCalledWith('/cache/search', 'POST', { clientCode: 'ERP', serviceCode: 'NEW_SERVICE', requestContent: '{"id":1}' });
  });

});
