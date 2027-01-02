import { StrictMode } from 'react';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import AuthorizedApp from './AuthorizedApp.jsx';

const permissions = { pages: { cacheOperations: true, aiChat: true, approvals: true }, operations: { read: true, update: true, approve: false, reject: false } };
const session = { username: 'editor', subject: 'u-1', issuer: 'https://identity.test', expiresAt: '2030-01-01' };
const reply = (data, status = 200) => ({ ok: status < 400, status, text: async () => data == null ? '' : JSON.stringify(data) });
const uuid = number => `11111111-1111-4111-8111-${String(number).padStart(12, '0')}`;
function deferred() { let resolve; const promise = new Promise(yes => { resolve = yes; }); return { promise, resolve }; }
function setup() {
  let revision = 0, sequence = 0; const listeners = new Set(), conversations = new Map();
  const auth = {
    getRpt: vi.fn().mockResolvedValue('rpt'), invalidateRpt: vi.fn(), expireSession: vi.fn(), logout: vi.fn(),
    getAccessRevision: () => revision, subscribeAccess: listener => { listeners.add(listener); return () => listeners.delete(listener); },
    changed() { revision++; listeners.forEach(listener => listener()); },
  };
  const backend = async (url, options) => {
    if (url.endsWith('/session')) return reply(session);
    if (url.endsWith('/permissions')) return reply(permissions);
    if (url.endsWith('/client-codes')) return reply(['ERP', 'CRM']);
    if (url.endsWith('/services')) return reply(['GIB', 'MERSIS']);
    if (url.endsWith('/cache/search')) return reply({ id: 7, version: 1, clientCode: 'ERP', serviceUsageId: 11, serviceCode: 'GIB', content: '{"old":true}' });
    if (url.endsWith('/conversations')) {
      const domain = JSON.parse(options.body).domain; const id = uuid(++sequence); conversations.set(id, domain);
      return reply({ id, domain }, 201);
    }
    if (options.method === 'DELETE') return reply(null, 204);
    if (url.endsWith('/chat')) {
      const body = JSON.parse(options.body), domain = conversations.get(body.conversationId);
      const id = body.message.includes('mersis') ? 8 : 7;
      return reply({ message: `${domain} yanıtı: ${body.message}`, records: [{ id, clientCode: 'ERP', serviceUsageId: 11, serviceCode: id === 7 ? 'GIB' : 'MERSIS' }], recordActions: { [id]: 'UPDATE' } });
    }
    if (url.endsWith('/cache/7')) return reply({ id: 7, version: 1, clientCode: 'ERP', serviceUsageId: 11, serviceCode: 'GIB', content: '{"old":true}' });
    throw new Error(`Unexpected API ${url}`);
  };
  const fetch = vi.fn(backend); vi.stubGlobal('fetch', fetch);
  const view = render(<StrictMode><AuthorizedApp auth={auth} /></StrictMode>);
  const calls = path => fetch.mock.calls.filter(([url]) => url.endsWith(path));
  return { ...view, auth, fetch, backend, calls };
}
async function send(message) {
  const input = await screen.findByLabelText('Agent’a mesajınız');
  fireEvent.change(input, { target: { value: message } });
  fireEvent.click(screen.getByRole('button', { name: 'Gönder' }));
}
async function ready() { await screen.findByLabelText('Agent’a mesajınız'); }
afterEach(() => vi.unstubAllGlobals());

describe('Conversation lifecycle', () => {
  it('creates lazily once in StrictMode and attaches the same ID to subsequent messages', async () => {
    const { calls } = setup(); await ready(); expect(calls('/conversations')).toHaveLength(0);
    await send('ilk'); await screen.findByText('OPERATIONS yanıtı: ilk');
    await send('ikinci'); await screen.findByText('OPERATIONS yanıtı: ikinci');
    expect(calls('/conversations')).toHaveLength(1);
    expect(JSON.parse(calls('/conversations')[0][1].body)).toEqual({ domain: 'OPERATIONS' });
    expect(calls('/chat').map(([, options]) => JSON.parse(options.body))).toEqual([
      { conversationId: uuid(1), message: 'ilk' }, { conversationId: uuid(1), message: 'ikinci' },
    ]);
    expect(screen.queryByRole('banner')).not.toBeInTheDocument(); expect(screen.getAllByRole('main')).toHaveLength(1);
  });
  it('uses the same conversation for GIB and MERSIS operations', async () => {
    const { calls } = setup(); await send('cache sorusu'); await screen.findByText('OPERATIONS yanıtı: cache sorusu');
    await send('mersis sorusu'); await screen.findByText('OPERATIONS yanıtı: mersis sorusu');
    expect(screen.getByText('OPERATIONS yanıtı: cache sorusu')).toBeVisible();
    expect(screen.getByRole('button', { name: /MERSIS · Kayıt #8/ })).toBeVisible();
    await send('cache devam'); await screen.findByText('OPERATIONS yanıtı: cache devam');
    expect(calls('/conversations')).toHaveLength(1);
    expect(calls('/chat').map(([, options]) => JSON.parse(options.body).conversationId)).toEqual([uuid(1), uuid(1), uuid(1)]);
  });
  it('preserves the selected record and draft across an unchanged permission refresh', async () => {
    const { auth, calls } = setup(); await send('bul'); await screen.findByText('OPERATIONS yanıtı: bul');
    fireEvent.click(screen.getByRole('button', { name: /GIB · Kayıt #7/ }));
    fireEvent.change(await screen.findByLabelText('Yeni response (JSON)'), { target: { value: '{"draft":"sakla"}' } });
    fireEvent.change(screen.getByLabelText('Değişiklik gerekçesi'), { target: { value: 'Gerekçe' } });
    expect(screen.getByLabelText('Yeni response (JSON)')).toHaveValue('{"draft":"sakla"}');
    act(() => auth.changed()); expect(screen.queryByLabelText('Yeni response (JSON)')).not.toBeInTheDocument();
    expect(await screen.findByLabelText('Yeni response (JSON)')).toHaveValue('{"draft":"sakla"}');
    expect(screen.getByLabelText('Değişiklik gerekçesi')).toHaveValue('Gerekçe');
    expect(calls('/cache/7')).toHaveLength(1);
    fireEvent.click(screen.getByRole('button', { name: '← Sohbete dön' }));
    await send('devam'); await screen.findByText('OPERATIONS yanıtı: devam'); expect(calls('/conversations')).toHaveLength(1);
  });
  it('switches between direct lookup and AI while preserving the chat and editor draft', async () => {
    const { calls } = setup(); await send('bul'); await screen.findByText('OPERATIONS yanıtı: bul');
    fireEvent.click(screen.getByRole('button', { name: 'Okuma/Güncelleme' }));
    expect(screen.queryByLabelText('Agent’a mesajınız')).not.toBeInTheDocument();
    await screen.findByRole('option', { name: 'GIB' });
    fireEvent.change(screen.getByLabelText('Client', { exact: true }), { target: { value: 'ERP' } });
    fireEvent.change(screen.getByLabelText('Servis'), { target: { value: 'GIB' } });
    fireEvent.change(screen.getByLabelText('Request body (JSON)'), { target: { value: '{"kimlikNo":"12300098706"}' } });
    fireEvent.click(screen.getByRole('button', { name: 'Kaydı sorgula' }));
    fireEvent.change(await screen.findByLabelText('Yeni response (JSON)'), { target: { value: '{"draft":true}' } });
    fireEvent.click(screen.getByRole('button', { name: 'AI Sohbet' }));
    expect(screen.getByText('OPERATIONS yanıtı: bul')).toBeVisible();
    fireEvent.click(screen.getByRole('button', { name: 'Okuma/Güncelleme' }));
    expect(screen.getByLabelText('Yeni response (JSON)')).toHaveValue('{"draft":true}');
    expect(calls('/cache/search')).toHaveLength(1);
    expect(calls('/conversations')).toHaveLength(1);
    expect(calls('/chat')).toHaveLength(1);
    expect(screen.getByRole('button', { name: 'Onaylar' })).toBeEnabled();
  });
  it('deletes only the current conversation and creates a fresh ID on the next message', async () => {
    const { calls } = setup(); await send('eski'); await screen.findByText('OPERATIONS yanıtı: eski');
    fireEvent.click(screen.getByRole('button', { name: 'Yeni sohbet' })); await screen.findByText('Yeni sohbet hazır');
    expect(calls(`/conversations/${uuid(1)}`)[0][1].method).toBe('DELETE');
    expect(screen.queryByText('OPERATIONS yanıtı: eski')).not.toBeInTheDocument();
    expect(calls('/conversations')).toHaveLength(1);
    await send('yeni'); await screen.findByText('OPERATIONS yanıtı: yeni');
    expect(JSON.parse(calls('/chat')[1][1].body).conversationId).toBe(uuid(2));
    expect(calls('/chat').every(([, options]) => options.method === 'POST')).toBe(true);
  });
  it('clears an untouched local chat without creating or deleting a server conversation', async () => {
    const { fetch } = setup(); await ready();
    fireEvent.click(screen.getByRole('button', { name: 'Yeni sohbet' })); await screen.findByText('Yeni sohbet hazır');
    expect(fetch.mock.calls.every(([, options]) => options.method === 'GET')).toBe(true);
  });
  it('preserves the current chat after a failed delete', async () => {
    const { fetch, backend, calls } = setup(); await send('sakla'); await screen.findByText('OPERATIONS yanıtı: sakla');
    fetch.mockImplementation((url, options) => options.method === 'DELETE' ? reply({ detail: 'Silinemedi' }, 503) : backend(url, options));
    fireEvent.click(screen.getByRole('button', { name: 'Yeni sohbet' })); await screen.findByText('Silinemedi');
    expect(screen.getByText('OPERATIONS yanıtı: sakla')).toBeVisible();
    await send('devam'); await screen.findByText('OPERATIONS yanıtı: devam'); expect(calls('/conversations')).toHaveLength(1);
  });
  it('handles expiry without silently resending the message in a new chat', async () => {
    const { fetch, backend, calls } = setup();
    fetch.mockImplementation((url, options) => url.endsWith('/chat') ? reply({ code: 'CONVERSATION_EXPIRED', detail: 'expired' }, 410) : backend(url, options));
    await send('sorgu'); expect(await screen.findByRole('alert')).toHaveTextContent('Yeni sohbet');
    expect(screen.getByLabelText('Agent’a mesajınız')).toHaveValue('sorgu'); expect(screen.getByRole('button', { name: 'Gönder' })).toBeDisabled();
    expect(calls('/chat')).toHaveLength(1); expect(calls('/conversations')).toHaveLength(1);
    fetch.mockImplementation(backend);
    fireEvent.click(screen.getByRole('button', { name: 'Yeni sohbet' })); await screen.findByText('Yeni sohbet hazır');
    await send('yeni'); await screen.findByText('OPERATIONS yanıtı: yeni'); expect(calls('/conversations')).toHaveLength(2);
  });
  it('treats a server-side missing conversation as already deleted during reset', async () => {
    const { fetch, backend } = setup(); await send('eski'); await screen.findByText('OPERATIONS yanıtı: eski');
    fetch.mockImplementation((url, options) => options.method === 'DELETE' ? reply({ code: 'CONVERSATION_NOT_FOUND' }, 404) : backend(url, options));
    fireEvent.click(screen.getByRole('button', { name: 'Yeni sohbet' })); await screen.findByText('Yeni sohbet hazır');
    expect(screen.queryByText('OPERATIONS yanıtı: eski')).not.toBeInTheDocument();
  });
  it('does not call chat if conversation creation fails or returns another domain', async () => {
    const { fetch, backend, calls } = setup();
    fetch.mockImplementation((url, options) => url.endsWith('/conversations') ? reply({ id: uuid(1), domain: 'CACHE' }) : backend(url, options));
    await send('saklanacak mesaj'); await screen.findByText('Sohbet başlatılamadı. Lütfen tekrar deneyin.');
    expect(calls('/chat')).toHaveLength(0); expect(screen.getByLabelText('Agent’a mesajınız')).toHaveValue('saklanacak mesaj');
  });
  it('allows manual retry after a busy response without creating another conversation', async () => {
    const { fetch, backend, calls } = setup(); let fail = true;
    fetch.mockImplementation((url, options) => url.endsWith('/chat') && fail ? reply({ code: 'CONVERSATION_BUSY', detail: 'Yanıt hazırlanıyor.' }, 409) : backend(url, options));
    await send('deneme'); await screen.findByText('Yanıt hazırlanıyor.'); fail = false;
    fireEvent.click(screen.getByRole('button', { name: 'Gönder' })); await screen.findByText('OPERATIONS yanıtı: deneme');
    expect(calls('/conversations')).toHaveLength(1); expect(calls('/chat')).toHaveLength(2);
  });
  it('ignores repeated submits while conversation creation is in flight', async () => {
    const { fetch, backend, calls } = setup(); const pending = deferred();
    fetch.mockImplementation((url, options) => url.endsWith('/conversations') ? pending.promise : backend(url, options));
    await send('bir'); const form = screen.getByLabelText('Agent’a mesajınız').closest('form');
    fireEvent.submit(form); fireEvent.submit(form);
    await waitFor(() => expect(calls('/conversations')).toHaveLength(1));
    await act(async () => pending.resolve(reply({ id: uuid(1), domain: 'OPERATIONS' })));
    await waitFor(() => expect(calls('/chat')).toHaveLength(1));
  });
  it('does not send a message if the session closes during conversation creation', async () => {
    const { fetch, backend, calls, unmount } = setup(); const pending = deferred();
    fetch.mockImplementation((url, options) => url.endsWith('/conversations') ? pending.promise : backend(url, options));
    await send('bir'); await waitFor(() => expect(calls('/conversations')).toHaveLength(1));
    unmount(); await act(async () => pending.resolve(reply({ id: uuid(1), domain: 'OPERATIONS' })));
    expect(calls('/chat')).toHaveLength(0);
  });
  it('discards delayed replies when effective permissions change', async () => {
    const { auth, fetch, backend, calls } = setup(); const pending = deferred();
    fetch.mockImplementation((url, options) => url.endsWith('/chat') ? pending.promise : backend(url, options));
    await send('bekle'); await waitFor(() => expect(calls('/chat')).toHaveLength(1));
    fetch.mockImplementation((url, options) => url.endsWith('/permissions')
      ? reply({ pages: { cacheOperations: true, aiChat: true, approvals: false }, operations: { read: true, update: false, approve: false, reject: false } }) : backend(url, options));
    act(() => auth.changed()); await screen.findByText('Erişim yetkileriniz güncellendi');
    await act(async () => pending.resolve(reply({ message: 'Geciken servis yanıtı', records: [] })));
    expect(screen.queryByText('Geciken servis yanıtı')).not.toBeInTheDocument();
    expect(screen.queryByText('bekle')).not.toBeInTheDocument();
    await send('mersis'); await screen.findByText('OPERATIONS yanıtı: mersis');
    expect(calls('/conversations')).toHaveLength(2);
  });
});
