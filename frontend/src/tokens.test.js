import { afterEach, describe, it, expect, vi } from 'vitest';
import { createTokenManager } from './tokens.js';

const jwt = (seconds = 180, marker = '') => `header.${btoa(JSON.stringify({ exp: Math.floor(Date.now() / 1000) + seconds, marker }))}.signature`;
const response = (token = jwt(), seconds = 180) => ({ ok: true, status: 200, json: async () => ({ access_token: token, expires_in: seconds }) });
function deferred() { let resolve, reject; const promise = new Promise((yes, no) => { resolve = yes; reject = no; }); return { promise, resolve, reject }; }
function setup() {
  const client = { token: 'login-access-token', updateToken: vi.fn().mockResolvedValue(false) };
  const fetch = vi.fn().mockResolvedValue(response()); vi.stubGlobal('fetch', fetch);
  const onSessionExpired = vi.fn();
  const onRptChanged = vi.fn();
  let active = true;
  const manager = createTokenManager({ client, config: { url: 'https://identity.example.com/', realm: 'cacher' }, audience: 'cacher-api', isActive: () => active, onSessionExpired, onRptChanged });
  return { manager, client, fetch, onSessionExpired, onRptChanged, deactivate: () => { active = false; manager.reset(); } };
}
afterEach(() => { vi.unstubAllGlobals(); vi.useRealTimers(); vi.restoreAllMocks(); });

describe('RPT token lifecycle', () => {
  it('obtains all granted permissions with resource names and caches the RPT only in memory', async () => {
    const storage = vi.spyOn(Storage.prototype, 'setItem');
    const { manager, client, fetch } = setup();
    const first = await manager.getRpt();
    expect(await manager.getRpt()).toBe(first);
    expect(fetch).toHaveBeenCalledOnce();
    expect(client.updateToken).toHaveBeenCalledWith(30);
    const [url, options] = fetch.mock.calls[0];
    expect(url).toBe('https://identity.example.com/realms/cacher/protocol/openid-connect/token');
    expect(options.headers).toEqual({ Authorization: 'Bearer login-access-token', 'Content-Type': 'application/x-www-form-urlencoded' });
    expect(Object.fromEntries(options.body)).toEqual({ grant_type: 'urn:ietf:params:oauth:grant-type:uma-ticket', audience: 'cacher-api', response_include_resource_name: 'true' });
    expect(options.credentials).toBe('omit'); expect(options.redirect).toBe('error');
    expect(storage).not.toHaveBeenCalled();
  });
  it('shares both refresh and RPT requests across concurrent callers', async () => {
    const { manager, client, fetch } = setup(); const refresh = deferred();
    client.updateToken.mockReturnValue(refresh.promise);
    const pending = [manager.getRpt(), manager.getRpt(), manager.refreshAccess()];
    expect(client.updateToken).toHaveBeenCalledOnce();
    refresh.resolve(false); const results = await Promise.all(pending);
    expect(results[0]).toBe(results[1]); expect(fetch).toHaveBeenCalledOnce();
  });
  it('renews an RPT before expiry', async () => {
    vi.useFakeTimers(); const { manager, fetch } = setup();
    const old = await manager.getRpt(); vi.advanceTimersByTime(151_000);
    fetch.mockResolvedValue(response(jwt(180, 'new')));
    expect(await manager.getRpt()).not.toBe(old); expect(fetch).toHaveBeenCalledTimes(2);
  });
  it('discards cached permissions when the login token refreshes', async () => {
    const { manager, client, fetch } = setup(); await manager.getRpt();
    client.token = 'renewed-login'; client.updateToken.mockResolvedValueOnce(true);
    await manager.getRpt(); expect(fetch).toHaveBeenCalledTimes(2);
    expect(fetch.mock.calls[1][1].headers.Authorization).toBe('Bearer renewed-login');
  });
  it('refreshes the login token once when Keycloak rejects it with 401', async () => {
    const { manager, client, fetch } = setup();
    fetch.mockResolvedValueOnce({ ok: false, status: 401 }).mockResolvedValueOnce(response());
    await manager.getRpt(); expect(client.updateToken.mock.calls).toEqual([[30], [-1]]); expect(fetch).toHaveBeenCalledTimes(2);
  });
  it('ends the session on a repeated Keycloak 401', async () => {
    const { manager, fetch, onSessionExpired } = setup(); fetch.mockResolvedValue({ ok: false, status: 401 });
    await expect(manager.getRpt()).rejects.toMatchObject({ status: 401 });
    expect(fetch).toHaveBeenCalledTimes(2); expect(onSessionExpired).toHaveBeenCalledOnce();
  });
  it('does not retry denied permissions or substitute the login token', async () => {
    const { manager, fetch, onSessionExpired } = setup(); fetch.mockResolvedValue({ ok: false, status: 403 });
    await expect(manager.getRpt()).rejects.toMatchObject({ status: 403 });
    expect(fetch).toHaveBeenCalledOnce(); expect(onSessionExpired).not.toHaveBeenCalled();
  });
  it('ends the session if refresh fails, without calling the permission endpoint', async () => {
    const { manager, client, fetch, onSessionExpired } = setup(); client.updateToken.mockRejectedValue(new Error('refresh expired'));
    await expect(manager.getRpt()).rejects.toMatchObject({ status: 401 });
    expect(fetch).not.toHaveBeenCalled(); expect(onSessionExpired).toHaveBeenCalledOnce();
  });
  it('does not restore a token from a delayed response after logout', async () => {
    const { manager, fetch, deactivate } = setup(); const pending = deferred();
    fetch.mockReturnValue(pending.promise); const token = manager.getRpt();
    await vi.waitFor(() => expect(fetch).toHaveBeenCalledOnce());
    deactivate(); expect(fetch.mock.calls[0][1].signal.aborted).toBe(true);
    pending.resolve(response()); await expect(token).rejects.toMatchObject({ status: 401 });
    await expect(manager.getRpt()).rejects.toMatchObject({ status: 401 });
  });
  it('does not request permissions if logout happens during refresh', async () => {
    const { manager, client, fetch, deactivate } = setup(); const refresh = deferred();
    client.updateToken.mockReturnValue(refresh.promise); const token = manager.getRpt();
    deactivate(); refresh.resolve(true);
    await expect(token).rejects.toMatchObject({ status: 401 }); expect(fetch).not.toHaveBeenCalled();
  });
  it('invalidates only the rejected token, leaving a newer RPT intact', async () => {
    const { manager, fetch } = setup(); const old = await manager.getRpt(); manager.invalidateRpt(old);
    fetch.mockResolvedValue(response(jwt(180, 'new'))); const current = await manager.getRpt();
    manager.invalidateRpt(old); expect(await manager.getRpt()).toBe(current); expect(fetch).toHaveBeenCalledTimes(2);
  });
  it.each([undefined, 'not-a-jwt', jwt(-10)])('rejects malformed or expired RPT: %s', async token => {
    const { manager, fetch } = setup(); fetch.mockResolvedValue({ ok: true, status: 200, json: async () => ({ access_token: token, expires_in: 180 }) });
    await expect(manager.getRpt()).rejects.toMatchObject({ status: 502 });
  });
  it('allows retry after a network failure without retaining a failed promise', async () => {
    const { manager, fetch } = setup(); fetch.mockRejectedValueOnce(new Error('offline'));
    await expect(manager.getRpt()).rejects.toMatchObject({ status: 503 });
    expect(await manager.getRpt()).toBeTruthy(); expect(fetch).toHaveBeenCalledTimes(2);
  });
  it('bounds a stalled RPT request with a timeout', async () => {
    vi.useFakeTimers(); const { manager, fetch } = setup();
    fetch.mockImplementation((url, options) => new Promise((resolve, reject) => options.signal.addEventListener('abort', () => reject(new Error('aborted')))));
    const result = expect(manager.getRpt()).rejects.toMatchObject({ status: 503 });
    await vi.advanceTimersByTimeAsync(15_000); await result;
  });
  it('notifies permission consumers when RPT is obtained, invalidated or cleared', async () => {
    const { manager, onRptChanged } = setup();
    const token = await manager.getRpt(); expect(onRptChanged).toHaveBeenCalledTimes(1);
    await manager.getRpt(); expect(onRptChanged).toHaveBeenCalledTimes(1);
    manager.invalidateRpt('older-token'); expect(onRptChanged).toHaveBeenCalledTimes(1);
    manager.invalidateRpt(token); expect(onRptChanged).toHaveBeenCalledTimes(2);
    await manager.getRpt(); expect(onRptChanged).toHaveBeenCalledTimes(3);
    manager.reset(); expect(onRptChanged).toHaveBeenCalledTimes(4);
  });

  it.each([new TypeError('offline'), Object.assign(new Error('server'), { response: { status: 503 } })])('keeps the session on a transient refresh failure', async error => {
    const { manager, client, onSessionExpired, onRptChanged } = setup();
    await manager.getRpt(); client.updateToken.mockRejectedValueOnce(error);
    await expect(manager.refreshAccess()).rejects.toMatchObject({ status: 503 });
    expect(onSessionExpired).not.toHaveBeenCalled(); expect(onRptChanged).toHaveBeenCalledTimes(2);
    expect(await manager.getRpt()).toBeTruthy();
  });

});
