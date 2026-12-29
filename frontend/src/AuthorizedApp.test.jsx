import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import AuthorizedApp from './AuthorizedApp.jsx';
import CacheWorkspace from './CacheWorkspace.jsx';
import { accessFor } from './permissions.js';

const identity = { subject: 'user-1', issuer: 'https://identity.example.com/realms/cacher', username: 'Backend kullanıcı', expiresAt: '2030-01-01T00:00:00Z' };
const rights = (first, second) => { const actions = first ?? second; return { pages: { cacheOperations: !!actions, aiChat: !!actions, approvals: actions?.update === true }, operations: { read: actions?.read === true, update: actions?.update === true, approve: false, reject: false } }; };
const reader = { read: true, update: false }, editor = { read: true, update: true };
const reply = (data, status = 200) => ({ ok: status < 400, status, text: async () => JSON.stringify(data) });
function deferred() { let resolve; const promise = new Promise(yes => { resolve = yes; }); return { promise, resolve }; }
function setup(permissions = rights(reader, null), session = identity) {
  let revision = 0; const listeners = new Set();
  const auth = {
    getRpt: vi.fn().mockResolvedValue('rpt'), invalidateRpt: vi.fn(), expireSession: vi.fn(), logout: vi.fn(),
    getAccessRevision: () => revision,
    subscribeAccess: listener => { listeners.add(listener); return () => listeners.delete(listener); },
    changed() { revision++; listeners.forEach(listener => listener()); },
  };
  const fetch = vi.fn(async url => reply(url.endsWith('/session') ? session : permissions)); vi.stubGlobal('fetch', fetch);
  const view = render(<AuthorizedApp auth={auth} />);
  return { auth, fetch, ...view };
}
afterEach(() => { vi.unstubAllGlobals(); vi.restoreAllMocks(); });

describe('Page and action access', () => {
  it.each([false, true])('preserves the Wizard step, staged changes and open editor across RPT renewal (temporary failure: %s)', async retry => {
    const permissions = rights(editor);
    const { fetch, auth } = setup(permissions);
    await screen.findByLabelText('Agent’a mesajınız');
    const records = {
      clients: { id: 1, version: 0, code: 'ERP', name: 'ERP' },
      'external-services': { id: 2, version: 0, code: 'GIB', name: 'Vergi', url: 'http://localhost:9090/query' },
      'service-usages': { id: 3, version: 0, cacheSeconds: 60, connectTimeout: 1000, socketTimeout: 2000 },
      'request-patterns': { id: 4, version: 0, itemPath: 'kimlikNo' },
      'response-patterns': { id: 5, version: 0, itemPath: 'result', itemPathValues: ['OK'] },
    };
    const respond = async url => {
      if (url.endsWith('/session')) return reply(identity);
      if (url.endsWith('/permissions')) return reply(permissions);
      const row = records[url.split('/').at(-1).split('?')[0]];
      return reply({ content: row ? [row] : [], totalElements: row ? 1 : 0, totalPages: 1, number: 0 });
    };
    fetch.mockImplementation(respond);
    fireEvent.click(screen.getByRole('button', { name: 'Wizard' }));
    for (let step = 0; step < 3; step++) {
      fireEvent.click(await screen.findByRole('radio', { name: /^Seç:/ }));
      if (step === 2) {
        fireEvent.click(screen.getByRole('button', { name: /^Düzenle:/ }));
        fireEvent.change(screen.getByLabelText('Cache Süresi (saniye)'), { target: { value: '180' } });
        fireEvent.click(screen.getByRole('button', { name: 'Tamam' }));
      }
      fireEvent.click(screen.getByRole('button', { name: 'Devam et' }));
    }
    fireEvent.click(await screen.findByRole('button', { name: 'Düzenle: kimlikNo' }));
    const input = screen.getByLabelText('Item Path');
    fireEvent.change(input, { target: { value: 'kimlikTipi + kimlikNo' } });
    const pending = deferred();
    fetch.mockImplementation(url => url.endsWith('/permissions') ? pending.promise : respond(url));
    act(() => auth.changed());
    // Verification blocks access while keeping the mounted draft in memory.
    expect(input).toBeInTheDocument();
    expect(input).not.toBeVisible();
    expect(input.closest('[inert]')).not.toBeNull();
    expect(screen.queryByRole('button', { name: 'Wizard' })).not.toBeInTheDocument();
    await act(async () => pending.resolve(reply(retry ? {} : permissions, retry ? 503 : 200)));
    if (retry) {
      expect(await screen.findByRole('alert')).toHaveTextContent('HTTP 503');
      expect(input).toBeInTheDocument();
      fetch.mockImplementation(respond);
      fireEvent.click(screen.getByRole('button', { name: 'Tekrar dene' }));
    }
    expect(await screen.findByLabelText('Item Path')).toBe(input);
    await waitFor(() => expect(input).toBeVisible());
    expect(input).toHaveValue('kimlikTipi + kimlikNo');
    expect(screen.getByRole('region', { name: 'İstek Şablonu' })).toBeVisible();
    fireEvent.click(screen.getByRole('button', { name: 'Tamam' }));
    fireEvent.click(screen.getByRole('radio', { name: /^Seç:/ }));
    fireEvent.click(screen.getByRole('button', { name: 'Devam et' }));
    fireEvent.click(await screen.findByRole('radio', { name: /^Seç:/ }));
    fireEvent.click(screen.getByRole('button', { name: 'Devam et' }));
    expect(screen.getByRole('region', { name: 'Bekleyen değişiklikler' })).toHaveTextContent('180');
    expect(screen.getByRole('region', { name: 'Bekleyen değişiklikler' })).toHaveTextContent('kimlikTipi + kimlikNo');
    expect(fetch.mock.calls.every(([, options]) => options.method === 'GET')).toBe(true);
  });
  it('clears the Wizard draft when update access is actually revoked', async () => {
    const { fetch, auth } = setup(rights(editor));
    await screen.findByLabelText('Agent’a mesajınız');
    fetch.mockResolvedValue(reply({ content: [], totalElements: 0, totalPages: 0, number: 0 }));
    fireEvent.click(screen.getByRole('button', { name: 'Wizard' }));
    fireEvent.click(screen.getByRole('radio', { name: 'Yeni tanım' }));
    const input = screen.getByLabelText('Code');
    fireEvent.change(input, { target: { value: 'PRIVATE_DRAFT' } });
    fetch.mockImplementation(async url => reply(url.endsWith('/session') ? identity : rights(reader)));
    act(() => auth.changed());
    expect(await screen.findByText('Cache tanımlamak için görüntüleme ve güncelleme yetkisi gereklidir.')).toBeVisible();
    expect(input).not.toBeInTheDocument();
    expect(screen.queryByDisplayValue('PRIVATE_DRAFT')).not.toBeInTheDocument();
    expect(screen.getByText('Erişim yetkileriniz güncellendi')).toBeVisible();
  });
  it('preserves a definition draft and its navigation guard across unchanged RPT renewal', async () => {
    const permissions = rights(editor);
    const { fetch, auth } = setup(permissions);
    await screen.findByLabelText('Agent’a mesajınız');
    fetch.mockResolvedValue(reply({ content: [{ id: 1, version: 0, code: 'ERP', name: 'ERP' }], totalElements: 1, totalPages: 1, number: 0 }));
    fireEvent.click(screen.getByRole('button', { name: 'Tanım Ekranları' }));
    fireEvent.click(screen.getByRole('button', { name: 'Client' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Düzenle: ERP' }));
    const input = screen.getByLabelText('Kayıt Name');
    fireEvent.change(input, { target: { value: 'Korunacak taslak' } });
    fetch.mockImplementation(async url => reply(url.endsWith('/session') ? identity : permissions));
    act(() => auth.changed());
    expect(await screen.findByLabelText('Kayıt Name')).toBe(input);
    await waitFor(() => expect(input).toBeVisible());
    expect(input).toHaveValue('Korunacak taslak');
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
    fireEvent.click(screen.getByRole('button', { name: 'AI Sohbet' }));
    expect(confirm).toHaveBeenCalledOnce();
    expect(input).toBeVisible();
  });
  it('opens Wizard and guards sidebar navigation and logout while drafting', async () => {
    const { fetch, auth } = setup(rights(editor));
    await screen.findByLabelText('Agent’a mesajınız');
    fetch.mockImplementation(async () => reply({ content: [{ id: 1, version: 0, code: 'ERP', name: 'ERP' }], totalElements: 1, totalPages: 1, number: 0 }));
    fireEvent.click(screen.getByRole('button', { name: 'Wizard' }));
    expect(screen.getByRole('region', { name: 'Client' })).toBeVisible();
    fireEvent.click(await screen.findByRole('radio', { name: 'Seç: ERP (#1)' }));
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
    fireEvent.click(screen.getByRole('button', { name: 'AI Sohbet' }));
    fireEvent.click(screen.getByRole('button', { name: 'Çıkış yap' }));
    expect(confirm).toHaveBeenCalledTimes(2);
    expect(auth.logout).not.toHaveBeenCalled();
    expect(screen.getByRole('radio', { name: 'Seç: ERP (#1)' })).toBeChecked();
    confirm.mockReturnValue(true);
    fireEvent.click(screen.getByRole('button', { name: 'AI Sohbet' }));
    expect(screen.queryByRole('region', { name: 'Client' })).not.toBeInTheDocument();
    expect(fetch.mock.calls.every(([, options]) => options.method === 'GET')).toBe(true);
  });
  it('offers definition mutations and guards navigation with pending edits', async () => {
    const { fetch, auth } = setup(rights(editor));
    await screen.findByLabelText('Agent’a mesajınız');
    fetch.mockImplementation(async () => reply({ content: [{ id: 1, version: 0, code: 'GIB', name: 'Vergi', url: 'http://localhost:9090/query' }], totalElements: 1, totalPages: 1, number: 0 }));
    fireEvent.click(screen.getByRole('button', { name: 'Tanım Ekranları' }));
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
    for (const name of ['Dış Servis', 'Client']) {
      fireEvent.click(screen.getByRole('button', { name }));
      await screen.findByRole('cell', { name: 'GIB' });
      expect(screen.getByRole('heading', { name })).toBeVisible();
      expect(screen.getByRole('button', { name: 'Yeni kayıt' })).toBeEnabled();
      expect(screen.queryByRole('button', { name: 'Seçilenleri sil' })).not.toBeInTheDocument();
      expect(screen.getByRole('button', { name: 'Sil: GIB (#1)' })).toBeEnabled();
      fireEvent.click(screen.getByRole('button', { name: 'Düzenle: GIB' }));
      fireEvent.change(screen.getByLabelText('Kayıt Name'), { target: { value: 'Taslak' } });
      fireEvent.click(screen.getByRole('button', { name: 'AI Sohbet' }));
      fireEvent.click(screen.getByRole('button', { name: 'Çıkış yap' }));
      expect(screen.getByLabelText('Kayıt Name')).toHaveValue('Taslak');
      expect(auth.logout).not.toHaveBeenCalled();
      confirm.mockReturnValueOnce(true);
      fireEvent.click(screen.getByRole('button', { name: 'Vazgeç' }));
    }
    expect(confirm).toHaveBeenCalledTimes(6);
    expect(fetch.mock.calls.every(([, options]) => options.method === 'GET')).toBe(true);
  });
  it.each(['menu', 'logout'])('guards %s against losing unsaved staleness changes', async destination => {
    const { auth, fetch } = setup(rights(editor));
    await screen.findByLabelText('Agent’a mesajınız');
    const client = { id: 7, code: 'ERP' }, service = { id: 9, code: 'GIB' };
    fetch.mockImplementation(async url => reply(url.endsWith('/options')
      ? { clients: [client], externalServices: [service] }
      : { content: [{ id: 10, version: 2, client, externalService: service, cacheSeconds: 60, connectTimeout: null, socketTimeout: null }], totalElements: 1, totalPages: 1, number: 0 }));
    fireEvent.click(screen.getByRole('button', { name: 'Tanım Ekranları' }));
    fireEvent.click(screen.getByRole('button', { name: 'Cacheleme Kuralları' }));
    fireEvent.click(screen.getByRole('button', { name: 'Bayatlama' }));
    await screen.findByRole('cell', { name: 'ERP' });
    fireEvent.click(screen.getByRole('button', { name: /^Düzenle:/ }));
    fireEvent.change(screen.getByLabelText('Cache Süresi (saniye)'), { target: { value: '180' } });
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
    const button = screen.getByRole('button', { name: destination === 'menu' ? 'Client' : 'Çıkış yap' });
    fireEvent.click(button);
    expect(confirm).toHaveBeenCalledOnce();
    expect(screen.getByLabelText('Cache Süresi (saniye)')).toHaveValue(180);
    expect(auth.logout).not.toHaveBeenCalled();
    confirm.mockReturnValue(true);
    fireEvent.click(button);
    if (destination === 'logout') expect(auth.logout).toHaveBeenCalledOnce();
    else {
      expect(screen.getByRole('heading', { name: 'Client' })).toBeVisible();
      // Unmount removes the guard; further navigation does not warn again.
      fireEvent.click(screen.getByRole('button', { name: 'Dış Servis' }));
      expect(confirm).toHaveBeenCalledTimes(2);
    }
  });
  it('groups client, external service and staleness definitions in a collapsible menu', async () => {
    setup(rights(reader));
    await screen.findByLabelText('Agent’a mesajınız');
    const definitions = screen.getByRole('button', { name: 'Tanım Ekranları' });
    expect(definitions).toHaveAttribute('aria-expanded', 'false');
    expect(screen.queryByRole('button', { name: 'Client' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Dış Servis' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Bayatlama' })).not.toBeInTheDocument();
    fireEvent.click(definitions);
    expect(definitions).toHaveAttribute('aria-expanded', 'true');
    fireEvent.click(screen.getByRole('button', { name: 'Client' }));
    expect(screen.getByRole('heading', { name: 'Client' })).toBeVisible();
    expect(screen.getByRole('button', { name: 'Client' })).toHaveAttribute('aria-current', 'page');
    fireEvent.click(screen.getByRole('button', { name: 'Dış Servis' }));
    expect(screen.getByRole('heading', { name: 'Dış Servis' })).toBeVisible();
    fireEvent.click(screen.getByRole('button', { name: 'Cacheleme Kuralları' }));
    fireEvent.click(screen.getByRole('button', { name: 'Bayatlama' }));
    expect(screen.getByRole('heading', { name: 'Bayatlama' })).toBeVisible();
    fireEvent.click(definitions);
    expect(definitions).toHaveAttribute('aria-expanded', 'false');
    expect(screen.queryByRole('button', { name: 'Dış Servis' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Bayatlama' })).not.toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Bayatlama' })).toBeVisible();
  });
  it('hides approvals from a reader without requesting approval data', async () => {
    const { fetch } = setup(rights(reader));
    await screen.findByLabelText('Agent’a mesajınız');
    expect(screen.queryByRole('button', { name: 'Onaylar' })).not.toBeInTheDocument();
    expect(screen.getByLabelText('Agent’a mesajınız')).toBeVisible();
    expect(fetch.mock.calls.some(([url]) => url.includes('/change-requests'))).toBe(false);
  });
  it('keeps approvals available to users with the required permissions', async () => {
    setup(rights(editor));
    await screen.findByLabelText('Agent’a mesajınız');
    expect(screen.getByRole('button', { name: 'Onaylar' })).toBeEnabled();
  });
  it.each(['CACHE', 'OPERATIONS'])('uses the same explicit read/update permissions for %s', domain => {
    for (const page of [true, false]) for (const read of [true, false]) for (const update of [true, false]) {
      expect(accessFor({ pages: { cacheOperations: page }, operations: { read, update } }, domain)).toEqual({ page, read: page && read, update: page && read && update });
    }
    expect(accessFor({ pages: { cacheOperations: 'true' }, operations: { read: 1, update: true } }, domain)).toEqual({ page: false, read: false, update: false });
    expect(accessFor(null, domain).update).toBe(false);
  });
  it('does not grant unknown domains and denies direct rendering of an unauthorized page', () => {
    expect(accessFor(rights(editor, editor), 'ADMIN').page).toBe(false);
    render(<CacheWorkspace domain="CACHE" permissions={rights(null, null)} />);
    expect(screen.getByRole('alert')).toHaveTextContent('görüntüleme yetkiniz bulunmuyor');
    expect(screen.queryByText(/Kayıt arama/)).not.toBeInTheDocument();
  });
  it.each([
    [rights(reader, null)],
    [rights(null, editor)],
  ])('shows one chat with a general greeting', async (permissions) => {
    const { fetch } = setup(permissions);
    await screen.findByLabelText('Agent’a mesajınız');
    expect(screen.queryByRole('banner')).not.toBeInTheDocument();
    expect(screen.getByText('Backend kullanıcı').closest('.sidebar-welcome')).toHaveTextContent('Backend kullanıcı, hoş geldin.');
    expect(screen.getByRole('log', { name: 'Sohbet' })).toHaveTextContent(/^Yapmak istediğiniz işlemi kısaca anlatabilir misiniz\?$/);
    expect(screen.queryByRole('navigation', { name: 'Çalışma alanları' })).not.toBeInTheDocument();
    expect(screen.getByText('Backend kullanıcı')).toBeVisible();
    expect(fetch.mock.calls.map(([url]) => url.split('/').at(-1)).sort()).toEqual(['permissions', 'session']);
    for (const [, options] of fetch.mock.calls) expect(options.headers.Authorization).toBe('Bearer rpt');
  });
  it('offers mixed permissions in the same conversation', async () => {
    setup(rights(reader, editor));
    await screen.findByLabelText('Agent’a mesajınız');
    expect(screen.getByText('Yapmak istediğiniz işlemi kısaca anlatabilir misiniz?')).toBeVisible();
    expect(screen.getAllByLabelText('Agent’a mesajınız')).toHaveLength(1);
  });
  it('shows a page-only user why records are unavailable even if update is true', async () => {
    setup(rights({ read: false, update: true }, null));
    expect(await screen.findByText(/Erişim yetkisi bulunamadı/)).toBeVisible();
    expect(screen.queryByText(/Görüntüleme ve güncelleme yetkiniz var/)).not.toBeInTheDocument();
  });
  it('shows an empty access state instead of defaulting to all permissions', async () => {
    setup(rights(null, null));
    expect(await screen.findByText('Erişim yetkisi bulunamadı')).toBeVisible();
    expect(screen.queryByRole('navigation', { name: 'Çalışma alanları' })).not.toBeInTheDocument();
  });
  it('uses subject when the backend username is absent', async () => {
    setup(rights(reader, null), { ...identity, username: null });
    expect(await screen.findByText('user-1')).toBeVisible();
  });
  it.each([null, {}, { ...identity, expiresAt: 'invalid' }])('rejects malformed session data', async session => {
    setup(rights(editor, editor), session);
    expect(await screen.findByRole('alert')).toHaveTextContent(session === null ? 'Sunucu yanıtı okunamadı' : 'Oturum bilgisi doğrulanamadı');
    expect(screen.queryByRole('navigation', { name: 'Çalışma alanları' })).not.toBeInTheDocument();
  });
  it('fails closed when the permissions endpoint fails, then allows explicit retry', async () => {
    const { fetch } = setup();
    fetch.mockImplementation(async url => url.endsWith('/permissions') ? reply({}, 503) : reply(identity));
    expect(await screen.findByRole('alert')).toHaveTextContent('HTTP 503');
    expect(screen.queryByRole('navigation', { name: 'Çalışma alanları' })).not.toBeInTheDocument();
    fetch.mockImplementation(async url => reply(url.endsWith('/session') ? identity : rights(reader, null)));
    fireEvent.click(screen.getByRole('button', { name: 'Tekrar dene' }));
    expect(await screen.findByLabelText('Agent’a mesajınız')).toBeVisible();
  });
  it('hides old permissions during token renewal and applies the reduced permissions', async () => {
    const { auth, fetch } = setup(rights(editor, editor)); await screen.findByLabelText('Agent’a mesajınız');
    const pending = deferred();
    fetch.mockImplementation(async url => url.endsWith('/permissions') ? pending.promise : reply(identity));
    act(() => auth.changed());
    expect(screen.queryByRole('navigation', { name: 'Çalışma alanları' })).not.toBeInTheDocument();
    expect(screen.queryByText(/Görüntüleme ve güncelleme yetkiniz var/)).not.toBeInTheDocument();
    await act(async () => pending.resolve(reply(rights(reader, null))));
    expect(await screen.findByLabelText('Agent’a mesajınız')).toBeVisible();
    expect(screen.getByText('Yapmak istediğiniz işlemi kısaca anlatabilir misiniz?')).toBeVisible();
    expect(screen.getByText('Erişim yetkileriniz güncellendi')).toBeVisible();
    fireEvent.click(screen.getByRole('button', { name: 'Bildirimi kapat' }));
    expect(screen.queryByText('Erişim yetkileriniz güncellendi')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Cache kaydı', exact: true })).not.toBeInTheDocument();
  });
  it('ignores a late response from an older permission revision', async () => {
    const { auth, fetch } = setup(rights(editor, editor)); await screen.findByLabelText('Agent’a mesajınız');
    const stale = deferred();
    fetch.mockImplementation(async url => url.endsWith('/permissions') ? stale.promise : reply(identity));
    act(() => auth.changed());
    await waitFor(() => expect(fetch).toHaveBeenCalledTimes(4));
    fetch.mockImplementation(async url => reply(url.endsWith('/session') ? identity : rights(null, null)));
    act(() => auth.changed()); await screen.findByText('Erişim yetkisi bulunamadı');
    await act(async () => stale.resolve(reply(rights(editor, editor))));
    expect(screen.queryByRole('navigation', { name: 'Çalışma alanları' })).not.toBeInTheDocument();
    expect(screen.getByText('Erişim yetkisi bulunamadı')).toBeVisible();
  });
});
