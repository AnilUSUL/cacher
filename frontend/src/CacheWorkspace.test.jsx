import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import CacheWorkspace from './CacheWorkspace.jsx';
import { createAgentApi } from './api.js';
const api = createAgentApi({ getRpt: async () => 'test-rpt' });
const permissions = { pages: { cacheOperations: true, aiChat: true, approvals: true }, operations: { read: true, update: true, approve: false, reject: false } };
const App = ({ domain = 'CACHE' }) => <CacheWorkspace session={{ username: 'editor' }} api={api} permissions={permissions} domain={domain} />;

const conversationId = '11111111-1111-4111-8111-111111111111';
const record = { id: 7, version: 2, clientCode: 'ERP', serviceUsageId: 11, serviceCode: 'GIB', content: '{"old":true}', ttlSeconds: 600 };
function mockApi({ failRefresh = false, failSave = false } = {}) {
  let current = { ...record }, pending, reads = 0;
  const fetch = vi.fn(async (url, options) => {
    let data;
    if (url.endsWith('/conversations')) data = { id: conversationId, domain: JSON.parse(options.body).domain };
    else if (options.method === 'DELETE' && url.includes('/conversations/')) data = null;
    else if (url.endsWith('/chat')) data = { message: 'Kaydı buldum.', records: [record] };
    else if (url.endsWith('/cache/7')) {
      if (failRefresh && ++reads === 2) throw new Error('Refresh failed');
      data = current;
    }
    else if (url.endsWith('/submit')) {
      if (failSave) return { ok: false, status: 400, text: async () => JSON.stringify({ detail: 'Kayıt güncellenemedi' }) };
      data = { request: { id: pending.id, cacheId: 7, status: 'PENDING_APPROVAL', submittedAt: '2026-10-25T12:00:00Z' } };
    }
    else if (url.endsWith('/previews')) {
      pending = { id: `preview-${current.version}`, cacheId: 7, beforeContent: current.content, afterContent: JSON.parse(options.body).response, reason: 'Düzeltme', expiresAt: '2030-01-01T00:00:00Z' };
      data = pending;
    }
    else throw new Error(`Unexpected request: ${url}`);
    return { ok: true, status: options.method === 'DELETE' ? 204 : 200, text: async () => JSON.stringify(data) };
  });
  vi.stubGlobal('fetch', fetch);
  return fetch;
}
async function selectRecord() {
  await screen.findByText('editor');
  fireEvent.change(screen.getByLabelText('Agent’a mesajınız'), { target: { value: 'GIB 1000000015' } });
  fireEvent.click(screen.getByRole('button', { name: 'Gönder' }));
  fireEvent.click(await screen.findByRole('button', { name: /GIB · Kayıt #7/ }));
  await waitFor(() => expect(screen.getByLabelText('Yeni response (JSON)')).toBeEnabled());
  fireEvent.change(screen.getByLabelText('Yeni response (JSON)'), { target: { value: '{"manual":"secret"}' } });
  fireEvent.change(screen.getByLabelText('Değişiklik gerekçesi'), { target: { value: 'Düzeltme' } });
}
describe('Cache editor workflow', () => {
  beforeEach(() => { vi.stubGlobal('scrollTo', vi.fn()); });
  it.each(['Cache kaydı güncelleme'])('starts the selected main process: %s', async label => {
    const fetch = mockApi(); render(<App domain="CACHE" />);
    await screen.findByText('editor');
    expect(screen.getByRole('group', { name: 'İşlem seçimi' }).querySelectorAll('button')).toHaveLength(1);
    fireEvent.click(screen.getByRole('button', { name: label, exact: true }));
    await screen.findByText('Kaydı buldum.');
    const call = fetch.mock.calls.find(([url]) => url.endsWith('/chat'));
    expect(JSON.parse(call[1].body)).toEqual({ conversationId, message: label });
    expect(screen.queryByRole('group', { name: 'İşlem seçimi' })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Yeni sohbet' }));
    expect(await screen.findByRole('group', { name: 'İşlem seçimi' })).toBeVisible();
  });
  it('preserves empty nested lists when a record is selected without writing it', async () => {
    const original = mockApi();
    const empty = { ...record, content: '{"name":"Example","result":{"items":[]}}' };
    const fetch = vi.fn((url, options) => {
      const data = url.endsWith('/chat') ? { message: 'Kaydı buldum.', records: [empty] }
        : url.endsWith('/cache/7') ? empty : null;
      return data ? Promise.resolve({ ok: true, text: async () => JSON.stringify(data) }) : original(url, options);
    });
    vi.stubGlobal('fetch', fetch);
    render(<App />); await screen.findByText('editor');
    fireEvent.change(screen.getByLabelText('Agent’a mesajınız'), { target: { value: 'GIB cache kaydını güncellemek istiyorum' } });
    fireEvent.click(screen.getByRole('button', { name: 'Gönder' }));
    const select = await screen.findByRole('button', { name: /GIB · Kayıt #7/ });
    expect(screen.queryByLabelText('Yeni response (JSON)')).not.toBeInTheDocument();
    expect(fetch.mock.calls.some(([url]) => url.endsWith('/cache/7'))).toBe(false);
    fireEvent.click(select);
    await screen.findByText('Kayıt düzenlemeye hazır');
    expect(JSON.parse(screen.getByLabelText('Mevcut response').value)).toEqual(JSON.parse(empty.content));
    expect(JSON.parse(screen.getByLabelText('Yeni response (JSON)').value)).toEqual(JSON.parse(empty.content));
    expect(fetch.mock.calls.some(([url]) => url.endsWith('/previews') || url.endsWith('/submit'))).toBe(false);
  });
  it('keeps the selection notice while typing and lets the user dismiss it', async () => {
    mockApi(); render(<App />);
    await selectRecord();
    expect(screen.getByText('Kayıt düzenlemeye hazır')).toBeVisible();
    fireEvent.click(screen.getByRole('button', { name: 'Bildirimi kapat' }));
    expect(screen.queryByText('Kayıt düzenlemeye hazır')).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '← Sohbete dön' }));
    fireEvent.click(screen.getByRole('button', { name: /GIB · Kayıt #7/ }));
    expect(await screen.findByText('Düzenlemeye devam edebilirsiniz')).toBeVisible();
    expect(screen.getByLabelText('Yeni response (JSON)').value).toBe('{"manual":"secret"}');
  });
  it.each([false, true])('shows typing dots only while a chat reply is pending (failure: %s)', async fail => {
    const original = mockApi();
    let resolveReply, rejectReply;
    const reply = new Promise((resolve, reject) => { resolveReply = resolve; rejectReply = reject; });
    vi.stubGlobal('fetch', vi.fn((url, options) => url.endsWith('/chat') ? reply : original(url, options)));
    render(<App />); await screen.findByText('editor');
    expect(screen.queryByRole('status', { name: 'Asistan yanıt hazırlıyor' })).not.toBeInTheDocument();
    fireEvent.change(screen.getByLabelText('Agent’a mesajınız'), { target: { value: 'GIB kaydını bul' } });
    fireEvent.click(screen.getByRole('button', { name: 'Gönder' }));
    const indicator = await screen.findByRole('status', { name: 'Asistan yanıt hazırlıyor' });
    expect(indicator.querySelectorAll('span')).toHaveLength(3);
    if (fail) rejectReply(new Error('Bağlantı hatası'));
    else resolveReply({ ok: true, text: async () => JSON.stringify({ message: 'Yanıt hazır.', records: [] }) });
    await screen.findByText(fail ? 'Sunucuya ulaşılamadı. Bağlantınızı kontrol edip tekrar deneyin.' : 'Yanıt hazır.');
    expect(screen.queryByRole('status', { name: 'Asistan yanıt hazırlıyor' })).not.toBeInTheDocument();
    expect(screen.getByLabelText('Agent’a mesajınız')).toBeEnabled();
  });
  it('keeps current cache content unchanged after submission', async () => {
    const fetch = mockApi(); render(<App />); await selectRecord();
    fireEvent.click(screen.getByRole('button', { name: 'Değişikliği önizle' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Onaya gönder' }));
    await screen.findByText('Talep onaya gönderildi');
    expect(JSON.parse(screen.getByLabelText('Mevcut response').value)).toEqual({ old: true });
    expect(JSON.parse(screen.getByLabelText('Yeni response (JSON)').value)).toEqual({ manual: 'secret' });
    expect(fetch.mock.calls.filter(([url]) => url.endsWith('/cache/7'))).toHaveLength(1);
    expect(fetch.mock.calls.some(([url]) => url.endsWith('/confirm'))).toBe(false);
  });
  it('shows one step at a time and preserves the draft when navigating back', async () => {
    const fetch = mockApi(); render(<App />);
    await screen.findByText('editor');
    expect(screen.getByRole('region', { name: 'Arama' })).toBeInTheDocument();
    expect(screen.queryByLabelText('Yeni response (JSON)')).not.toBeInTheDocument();
    expect(screen.queryByRole('navigation', { name: 'İşlem adımları' })).not.toBeInTheDocument();
    await selectRecord();
    expect(screen.queryByRole('log')).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '← Sohbete dön' }));
    expect(screen.getByRole('log')).toHaveTextContent('Kaydı buldum.');
    fireEvent.click(screen.getByRole('button', { name: /Kayıt #7/ }));
    await screen.findByLabelText('Yeni response (JSON)');
    expect(screen.getByLabelText('Yeni response (JSON)')).toHaveValue('{"manual":"secret"}');
    expect(screen.getByLabelText('Değişiklik gerekçesi')).toHaveValue('Düzeltme');
    fireEvent.click(screen.getByRole('button', { name: 'Değişikliği önizle' }));
    await screen.findByRole('region', { name: 'Değişiklik önizlemesi' });
    expect(screen.queryByLabelText('Yeni response (JSON)')).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '← Düzenlemeye dön' }));
    expect(screen.getByLabelText('Yeni response (JSON)')).toHaveValue('{"manual":"secret"}');
    expect(screen.queryByRole('navigation', { name: 'İşlem adımları' })).not.toBeInTheDocument();
    expect(fetch.mock.calls.filter(([url]) => url.endsWith('/cache/7'))).toHaveLength(1);
    expect(fetch.mock.calls.some(([url]) => url.endsWith('/submit'))).toBe(false);
  });
  it('shows a red focused notice for unchanged content without requesting preview or save', async () => {
    const fetch = mockApi(); render(<App />); await selectRecord();
    fireEvent.change(screen.getByLabelText('Yeni response (JSON)'), { target: { value: '{ "old" : true }' } });
    fireEvent.change(screen.getByLabelText('Değişiklik gerekçesi'), { target: { value: '' } });
    fireEvent.click(screen.getByRole('button', { name: 'Değişikliği önizle' }));
    const warning = await screen.findByRole('alert');
    expect(warning).toHaveTextContent('Kaydedilecek bir değişiklik bulunamadı');
    expect(warning).toHaveClass('save-warning');
    expect(warning).toHaveFocus();
    expect(window.scrollTo).toHaveBeenCalledWith({ top: 0, left: 0, behavior: 'smooth' });
    expect(fetch.mock.calls.some(([url]) => url.endsWith('/previews') || url.endsWith('/submit'))).toBe(false);
    fireEvent.change(screen.getByLabelText('Yeni response (JSON)'), { target: { value: '{"old":false}' } });
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Değişikliği önizle' }));
    await screen.findByText('Değişiklik gerekçesini girin.');
    expect(fetch.mock.calls.some(([url]) => url.endsWith('/previews'))).toBe(false);
  });
  it('announces successful saves at the top and keeps the notice on the next edit', async () => {
    mockApi(); render(<App />); await selectRecord();
    expect(screen.queryByText('Talep onaya gönderildi')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Kaydı yenile' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Tekrar dene' })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Değişikliği önizle' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Onaya gönder' }));
    const heading = await screen.findByText('Talep onaya gönderildi');
    expect(heading.closest('[role="status"]')).toHaveFocus();
    expect(window.scrollTo).toHaveBeenCalledWith({ top: 0, left: 0, behavior: 'smooth' });
    expect(screen.getByText(/GIB · Kayıt #7 için değişiklik/)).toBeInTheDocument();
    await waitFor(() => expect(screen.getByLabelText('Yeni response (JSON)')).toBeEnabled());
    fireEvent.change(screen.getByLabelText('Yeni response (JSON)'), { target: { value: '{"next":true}' } });
    expect(screen.getByText('Talep onaya gönderildi')).toBeVisible();
  });
  it('shows save failures only in a red focused info box', async () => {
    mockApi({ failSave: true }); render(<App />); await selectRecord();
    fireEvent.click(screen.getByRole('button', { name: 'Değişikliği önizle' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Onaya gönder' }));
    await screen.findByText('Kayıt güncellenemedi');
    expect(screen.queryByText('Talep onaya gönderildi')).not.toBeInTheDocument();
    expect(screen.getByRole('alert')).toHaveTextContent('Kayıt güncellenemedi');
    expect(screen.getByRole('alert')).toHaveClass('save-warning');
    await waitFor(() => expect(screen.getByRole('alert')).toHaveFocus());
    expect(window.scrollTo).toHaveBeenCalled();
  });
  it('creates new proposals for the same selected cache without another search', async () => {
    const fetch = mockApi(); render(<App />); await selectRecord();
    for (const version of [2, 3, 4]) {
      fireEvent.change(screen.getByLabelText('Yeni response (JSON)'), { target: { value: JSON.stringify({ revision: version }) } });
      fireEvent.change(screen.getByLabelText('Değişiklik gerekçesi'), { target: { value: 'Yeni düzeltme' } });
      fireEvent.click(screen.getByRole('button', { name: 'Değişikliği önizle' }));
      fireEvent.click(await screen.findByRole('button', { name: 'Onaya gönder' }));
      await screen.findByText('Talep onaya gönderildi');
      expect(JSON.parse(screen.getByLabelText('Yeni response (JSON)').value)).toEqual({ revision: version });
      expect(JSON.parse(screen.getByLabelText('Mevcut response').value)).toEqual({ old: true });
      expect(screen.getByLabelText('Değişiklik gerekçesi')).toHaveValue('Yeni düzeltme');
    }
    const previews = fetch.mock.calls.filter(([url]) => url.endsWith('/previews')).map(([, options]) => JSON.parse(options.body));
    expect(previews.map(p => p.version)).toEqual([2, 2, 2]);
    expect(previews.every(p => p.cacheId === 7)).toBe(true);
    expect(fetch.mock.calls.filter(([url]) => url.endsWith('/chat'))).toHaveLength(1);
  });
  it('previews before saving, sends RPT, and keeps manual response out of chat', async () => {
    const fetch = mockApi();
    render(<App />);
    await selectRecord();
    fireEvent.click(screen.getByRole('button', { name: 'Değişikliği önizle' }));
    const confirm = await screen.findByRole('button', { name: 'Onaya gönder' });
    expect(fetch.mock.calls.some(([url]) => url.endsWith('/submit'))).toBe(false);
    const chat = fetch.mock.calls.find(([url]) => url.endsWith('/chat'));
    expect(JSON.parse(chat[1].body)).toEqual({ conversationId, message: 'GIB 1000000015' });
    const preview = fetch.mock.calls.find(([url]) => url.endsWith('/previews'));
    expect(preview[1].headers.Authorization).toBe('Bearer test-rpt');
    expect(preview[1].headers['X-CSRF-TOKEN']).toBeUndefined();
    expect(JSON.parse(preview[1].body)).toMatchObject({ cacheId: 7, version: 2, response: '{"manual":"secret"}' });
    fireEvent.click(confirm);
    await screen.findByText('Talep onaya gönderildi');
    expect(screen.queryByText(/Kaydedildi\. Kayıt/)).not.toBeInTheDocument();
    expect(document.getElementById('status')).toBeNull();
    expect(fetch.mock.calls.filter(([url]) => url.endsWith('/submit'))).toHaveLength(1);
  });
  it('invalidates a preview when the user edits the response and rejects invalid JSON locally', async () => {
    const fetch = mockApi(); render(<App />); await selectRecord();
    fireEvent.click(screen.getByRole('button', { name: 'Değişikliği önizle' }));
    await screen.findByRole('region', { name: 'Değişiklik önizlemesi' });
    fireEvent.click(screen.getByRole('button', { name: '← Düzenlemeye dön' }));
    fireEvent.change(screen.getByLabelText('Yeni response (JSON)'), { target: { value: '{broken' } });
    expect(screen.queryByRole('region', { name: 'Değişiklik önizlemesi' })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Değişikliği önizle' }));
    await screen.findByText(/geçerli ve null olmayan/);
    expect(fetch.mock.calls.filter(([url]) => url.endsWith('/previews'))).toHaveLength(1);
    expect(fetch.mock.calls.some(([url]) => url.endsWith('/submit'))).toBe(false);
  });
});
