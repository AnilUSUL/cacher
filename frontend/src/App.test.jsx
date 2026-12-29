import { StrictMode } from 'react';
import { describe, it, expect, vi } from 'vitest';
import { render, screen, fireEvent, act, waitFor, within } from '@testing-library/react';
import App from './App.jsx';
import { createAuth } from './auth.js';

function setup({ authenticated = false, initError = false } = {}) {
  vi.stubGlobal('fetch', vi.fn(async url => {
    if (url.endsWith('/token')) return { ok: true, status: 200, json: async () => ({
      access_token: `header.${btoa(JSON.stringify({ exp: Math.floor(Date.now() / 1000) + 180 }))}.signature`, expires_in: 180,
    }) };
    const data = url.endsWith('/session') ? { subject: 'user-1', issuer: 'http://localhost:8180/realms/cacher', username: 'ali', expiresAt: '2030-01-01T00:00:00Z' }
      : { pages: { cacheOperations: true, aiChat: true, approvals: false }, operations: { read: true, update: false, approve: false, reject: false } };
    return { ok: true, status: 200, text: async () => JSON.stringify(data) };
  }));
  const client = {
    authenticated,
    token: 'private-access-token', refreshToken: 'private-refresh-token', idToken: 'private-id-token',
    tokenParsed: { preferred_username: 'ali' },
    init: initError ? vi.fn().mockRejectedValue(new Error('Sensitive upstream detail')) : vi.fn().mockResolvedValue(authenticated),
    updateToken: vi.fn().mockResolvedValue(false),
    login: vi.fn().mockResolvedValue(), logout: vi.fn().mockResolvedValue(),
    clearToken: vi.fn(function () { this.authenticated = false; this.token = undefined; this.refreshToken = undefined; this.idToken = undefined; this.onAuthLogout(); }),
  };
  const auth = createAuth(client, 'http://localhost:5173/');
  const view = render(<StrictMode><App auth={auth} /></StrictMode>);
  return { client, auth, ...view };
}

describe('Keycloak login', () => {
  it('initializes once under StrictMode and redirects using authorization code + PKCE', async () => {
    const { client } = setup();
    const fetch = globalThis.fetch;
    fireEvent.click(await screen.findByRole('button', { name: 'Giriş yap' }));
    expect(client.init).toHaveBeenCalledTimes(1);
    expect(client.init).toHaveBeenCalledWith(expect.objectContaining({ flow: 'standard', pkceMethod: 'S256', onLoad: 'check-sso', checkLoginIframe: false }));
    expect(client.login).toHaveBeenCalledWith({ redirectUri: 'http://localhost:5173/', idpHint: 'mock-adfs' });
    expect(screen.queryByLabelText('Parola')).not.toBeInTheDocument();
    expect(fetch).not.toHaveBeenCalled();
  });
  it('shows the logged-in user and logs out through Keycloak without discarding the ID token early', async () => {
    const { client, auth } = setup({ authenticated: true });
    expect(await screen.findByText('ali')).toBeVisible();
    expect(screen.getByRole('button', { name: 'Gönder' })).toBeDisabled();
    expect(JSON.stringify(auth.getSnapshot())).not.toContain('private-');
    const sidebar = within(screen.getByRole('complementary', { name: 'Uygulama menüsü' }));
    fireEvent.click(sidebar.getByRole('button', { name: 'Çıkış yap' }));
    expect(client.logout).toHaveBeenCalledWith({ redirectUri: 'http://localhost:5173/' });
    expect(client.clearToken).not.toHaveBeenCalled();
  });
  it('shows a safe error and offers a full reload after initialization failure', async () => {
    setup({ initError: true });
    expect(await screen.findByRole('alert')).toHaveTextContent('Kimlik doğrulama bağlantısı kurulamadı');
    expect(screen.queryByText(/Sensitive upstream/)).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Tekrar dene' })).toBeEnabled();
    expect(screen.queryByRole('button', { name: 'Giriş yap' })).not.toBeInTheDocument();
  });
  it.each(['login', 'logout'])('allows retry after a failed %s redirect', async action => {
    const { client } = setup({ authenticated: action === 'logout' });
    const name = action === 'logout' ? 'Çıkış yap' : 'Giriş yap';
    client[action].mockRejectedValueOnce(new Error('network error'));
    fireEvent.click(await screen.findByRole('button', { name }));
    expect(await screen.findByRole('alert')).toHaveTextContent(/tekrar deneyin/);
    expect(screen.getByRole('button', { name })).toBeEnabled();
  });
  it('clears expired credentials and asks for login again', async () => {
    const { client } = setup({ authenticated: true });
    await screen.findByText('ali');
    client.updateToken.mockRejectedValue(new Error('expired refresh'));
    await act(async () => client.onTokenExpired());
    await waitFor(() => expect(client.clearToken).toHaveBeenCalledOnce());
    expect(within(screen.getByRole('alert')).getByText('Oturumunuz sona erdi', { exact: true })).toBeVisible();
    expect(within(screen.getByRole('alert')).queryByRole('heading')).not.toBeInTheDocument();
    expect(screen.getByRole('alert')).not.toHaveTextContent('Kaydedilmemiş yerel değişiklikler');
    expect(screen.getByRole('button', { name: 'Giriş yap' })).toBeEnabled();
    expect(screen.queryByText('ali')).not.toBeInTheDocument();
  });
  it('does not persist tokens and removes subscriptions after unmount', async () => {
    const storage = vi.spyOn(Storage.prototype, 'setItem');
    const { client, unmount } = setup({ authenticated: true });
    await screen.findByLabelText('Agent’a mesajınız');
    expect(storage).not.toHaveBeenCalled();
    unmount();
    act(() => client.onTokenExpired());
    storage.mockRestore();
  });
  it('renews an expired access token without closing the logged-in screen', async () => {
    const { client } = setup({ authenticated: true });
    await screen.findByLabelText('Agent’a mesajınız');
    client.updateToken.mockResolvedValueOnce(true);
    await act(async () => client.onTokenExpired());
    expect(client.clearToken).not.toHaveBeenCalled();
    expect(await screen.findByText('ali')).toBeVisible();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });
  it('keeps the current Wizard step and entered values when Keycloak renews the access token and RPT', async () => {
    const { client } = setup({ authenticated: true });
    const original = fetch.getMockImplementation();
    fetch.mockImplementation(async (url, options) => {
      if (url.endsWith('/permissions')) return { ok: true, status: 200, text: async () => JSON.stringify({
        pages: { cacheOperations: true, aiChat: true, approvals: true },
        operations: { read: true, update: true, approve: false, reject: false },
      }) };
      if (url.includes('/clients?') || url.includes('/external-services?')) return {
        ok: true, status: 200, text: async () => JSON.stringify({ content: [], totalElements: 0, totalPages: 0, number: 0 }),
      };
      return original(url, options);
    });
    await screen.findByLabelText('Agent’a mesajınız');
    fireEvent.click(screen.getByRole('button', { name: 'Wizard' }));
    fireEvent.click(screen.getByRole('radio', { name: 'Yeni tanım' }));
    fireEvent.change(screen.getByLabelText('Code'), { target: { value: 'NEW_CLIENT' } });
    fireEvent.change(screen.getByLabelText('Name'), { target: { value: 'Yeni istemci' } });
    fireEvent.click(screen.getByRole('button', { name: 'Devam et' }));
    await screen.findByText(/Yeni tanım seçeneğiyle kayıt hazırlayabilirsiniz/);
    fireEvent.click(screen.getByRole('radio', { name: 'Yeni tanım' }));
    const input = screen.getByLabelText('Code');
    fireEvent.change(input, { target: { value: 'NEW_SERVICE' } });
    fireEvent.change(screen.getByLabelText('URL'), { target: { value: 'https://example.test/query' } });
    const tokenCalls = fetch.mock.calls.filter(([url]) => url.endsWith('/token')).length;
    client.updateToken.mockResolvedValueOnce(true);
    await act(async () => client.onTokenExpired());
    await waitFor(() => expect(fetch.mock.calls.filter(([url]) => url.endsWith('/token'))).toHaveLength(tokenCalls + 1));
    await waitFor(() => expect(input).toBeVisible());
    expect(screen.getByRole('region', { name: 'Dış Servis' })).toBeVisible();
    expect(screen.getByLabelText('Code')).toBe(input);
    expect(input).toHaveValue('NEW_SERVICE');
    expect(screen.getByLabelText('URL')).toHaveValue('https://example.test/query');
    expect(client.clearToken).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('button', { name: 'Geri' }));
    expect(screen.getByLabelText('Code')).toHaveValue('NEW_CLIENT');
    expect(screen.getByLabelText('Name')).toHaveValue('Yeni istemci');
  });
  it('shows denied RPT access and can retry after permissions are granted', async () => {
    const { auth } = setup({ authenticated: true });
    globalThis.fetch.mockResolvedValueOnce({ ok: false, status: 403 });
    expect(await screen.findByRole('alert')).toHaveTextContent('erişim izniniz bulunmuyor');
    expect(auth.getSnapshot().status).toBe('authenticated');
    fireEvent.click(screen.getByRole('button', { name: 'Tekrar dene' }));
    expect(await screen.findByLabelText('Agent’a mesajınız')).toBeVisible();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('keeps a draft message after a transient refresh failure and recovers on retry', async () => {
    const { client, auth } = setup({ authenticated: true });
    await screen.findByLabelText('Agent’a mesajınız');
    fireEvent.change(screen.getByLabelText('Agent’a mesajınız'), { target: { value: 'Korunacak mesaj' } });
    client.updateToken.mockRejectedValue(new TypeError('offline'));
    await act(async () => client.onTokenExpired());
    expect(await screen.findByRole('alert')).toHaveTextContent('çalışma alanınız bellekte korunuyor');
    expect(auth.getSnapshot().status).toBe('authenticated'); expect(client.clearToken).not.toHaveBeenCalled();
    client.updateToken.mockResolvedValue(false);
    fireEvent.click(screen.getByRole('button', { name: 'Tekrar dene' }));
    expect(await screen.findByLabelText('Agent’a mesajınız')).toHaveValue('Korunacak mesaj');
  });

  it('reacquires permissions after a business 403 without replaying the rejected write', async () => {
    const { client } = setup({ authenticated: true });
    await screen.findByLabelText('Agent’a mesajınız');
    const original = fetch.getMockImplementation();
    let revoked = false;
    fetch.mockImplementation(async (url, options) => {
      if (url.endsWith('/conversations')) {
        revoked = true;
        return { ok: false, status: 403, text: async () => JSON.stringify({ code: 'FORBIDDEN' }) };
      }
      if (url.endsWith('/permissions') && revoked) return { ok: true, status: 200, text: async () => JSON.stringify({ pages: { cacheOperations: false, aiChat: false, approvals: false }, operations: { read: false, update: false, approve: false, reject: false } }) };
      return original(url, options);
    });
    fireEvent.change(screen.getByLabelText('Agent’a mesajınız'), { target: { value: 'Cache kaydını bul' } });
    fireEvent.click(screen.getByRole('button', { name: 'Gönder' }));
    expect(await screen.findByText('Erişim yetkisi bulunamadı')).toBeVisible();
    expect(screen.getByText('Erişim yetkileriniz güncellendi')).toBeVisible();
    expect(fetch.mock.calls.filter(([url]) => url.endsWith('/token'))).toHaveLength(2);
    expect(fetch.mock.calls.filter(([url]) => url.endsWith('/conversations'))).toHaveLength(1);
    expect(fetch.mock.calls.filter(([url]) => url.endsWith('/chat'))).toHaveLength(0);
    expect(client.clearToken).not.toHaveBeenCalled();
  });

  it('stops on metadata 403 without starting an RPT reload loop', async () => {
    setup({ authenticated: true });
    const original = fetch.getMockImplementation();
    fetch.mockImplementation(async (url, options) => url.endsWith('/permissions')
      ? { ok: false, status: 403, text: async () => '{}' } : original(url, options));
    expect(await screen.findByRole('alert')).toHaveTextContent('yetkiniz bulunmuyor');
    expect(screen.queryByLabelText('Agent’a mesajınız')).not.toBeInTheDocument();
    expect(fetch.mock.calls.filter(([url]) => url.endsWith('/token'))).toHaveLength(1);
    expect(fetch.mock.calls.filter(([url]) => url.endsWith('/permissions'))).toHaveLength(1);
    fireEvent.click(screen.getByRole('button', { name: 'Tekrar dene' }));
    await waitFor(() => expect(fetch.mock.calls.filter(([url]) => url.endsWith('/permissions'))).toHaveLength(2));
    expect(await screen.findByRole('alert')).toHaveTextContent('yetkiniz bulunmuyor');
    expect(fetch.mock.calls.filter(([url]) => url.endsWith('/token'))).toHaveLength(1);
  });

});
