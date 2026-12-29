import { afterEach, it, expect, vi } from 'vitest';

const reply = (status, data = {}) => ({ ok: status < 400, status, text: async () => JSON.stringify(data) });
const makeAuth = () => ({ getRpt: vi.fn().mockResolvedValue('rpt'), invalidateRpt: vi.fn(), expireSession: vi.fn() });
afterEach(() => { vi.unstubAllGlobals(); vi.unstubAllEnvs(); vi.resetModules(); });
it.each(['localhost', '127.0.0.1'])('sends only RPT Bearer with cookies omitted: %s', async hostname => {
  vi.stubEnv('VITE_API_BASE_URL', '');
  vi.stubGlobal('window', { location: { hostname } });
  const fetch = vi.fn().mockResolvedValue(reply(200)); vi.stubGlobal('fetch', fetch);
  const { createAgentApi } = await import('./api.js');
  await createAgentApi(makeAuth())('/chat', 'POST', { message: 'test' });
  expect(fetch).toHaveBeenCalledWith(`http://${hostname}:8080/api/v1/agent/chat`, {
    method: 'POST', credentials: 'omit', cache: 'no-store', redirect: 'error',
    headers: { Authorization: 'Bearer rpt', 'Content-Type': 'application/json' }, body: '{"message":"test"}',
  });
});
it('preserves an explicitly configured backend address', async () => {
  vi.stubEnv('VITE_API_BASE_URL', 'https://api.example.com/');
  const fetch = vi.fn().mockResolvedValue(reply(200)); vi.stubGlobal('fetch', fetch);
  const { createAgentApi } = await import('./api.js'); await createAgentApi(makeAuth())('/session');
  expect(fetch.mock.calls[0][0]).toBe('https://api.example.com/api/v1/agent/session');
});
it('renews a rejected RPT and retries a read exactly once', async () => {
  const fetch = vi.fn().mockResolvedValueOnce(reply(401)).mockResolvedValueOnce(reply(200, { username: 'ali' })); vi.stubGlobal('fetch', fetch);
  const auth = makeAuth(); auth.getRpt.mockResolvedValueOnce('old').mockResolvedValueOnce('new');
  const { createAgentApi } = await import('./api.js');
  expect(await createAgentApi(auth)('/session')).toEqual({ username: 'ali' });
  expect(auth.invalidateRpt).toHaveBeenCalledWith('old');
  expect(fetch.mock.calls[1][1].headers.Authorization).toBe('Bearer new');
  expect(auth.expireSession).not.toHaveBeenCalled();
});
it('stops retrying after the second 401 and ends the session', async () => {
  const fetch = vi.fn().mockResolvedValue(reply(401)); vi.stubGlobal('fetch', fetch);
  const auth = makeAuth(); const { createAgentApi } = await import('./api.js');
  await expect(createAgentApi(auth)('/session')).rejects.toMatchObject({ status: 401 });
  expect(fetch).toHaveBeenCalledTimes(2); expect(auth.expireSession).toHaveBeenCalledOnce();
});
it.each(['POST', 'DELETE'])('never automatically replays %s after a 401', async method => {
  const fetch = vi.fn().mockResolvedValue(reply(401)); vi.stubGlobal('fetch', fetch);
  const auth = makeAuth(); const { createAgentApi } = await import('./api.js');
  await expect(createAgentApi(auth)('/previews/id/submit', method, {})).rejects.toMatchObject({ status: 401 });
  expect(fetch).toHaveBeenCalledOnce(); expect(auth.invalidateRpt).toHaveBeenCalledWith('rpt');
});
it.each([403, 500])('does not replay HTTP %s', async status => {
  const fetch = vi.fn().mockResolvedValue(reply(status)); vi.stubGlobal('fetch', fetch);
  const auth = makeAuth(); const { createAgentApi } = await import('./api.js');
  await expect(createAgentApi(auth)('/cache/1')).rejects.toMatchObject({ status });
  expect(fetch).toHaveBeenCalledOnce();
  if (status === 403) expect(auth.invalidateRpt).toHaveBeenCalledWith('rpt');
  else expect(auth.invalidateRpt).not.toHaveBeenCalled();
});
it('does not send anything to the backend when RPT acquisition fails', async () => {
  const fetch = vi.fn(); vi.stubGlobal('fetch', fetch);
  const auth = makeAuth(); auth.getRpt.mockRejectedValue(new Error('no permission'));
  const { createAgentApi } = await import('./api.js');
  await expect(createAgentApi(auth)('/session')).rejects.toThrow('no permission'); expect(fetch).not.toHaveBeenCalled();
});
it('does not replay a write after network failure', async () => {
  const fetch = vi.fn().mockRejectedValue(new TypeError('offline')); vi.stubGlobal('fetch', fetch);
  const { createAgentApi } = await import('./api.js');
  await expect(createAgentApi(makeAuth())('/previews/id/submit', 'POST', {})).rejects.toMatchObject({ code: 'NETWORK_ERROR', uncertain: true });
  expect(fetch).toHaveBeenCalledOnce();
});
it.each(['/session', '/permissions'])('does not trigger a token reload loop for metadata 403: %s', async path => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(reply(403)));
  const auth = makeAuth(); const { createAgentApi } = await import('./api.js');
  await expect(createAgentApi(auth)(path)).rejects.toMatchObject({ status: 403 });
  expect(auth.invalidateRpt).not.toHaveBeenCalled();
});
it('marks a server error on a write as uncertain, but a read as safe to retry', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(reply(503)));
  const { createAgentApi } = await import('./api.js'); const api = createAgentApi(makeAuth());
  await expect(api('/previews/id/submit', 'POST', {})).rejects.toMatchObject({ uncertain: true });
  await expect(api('/cache/7')).rejects.toMatchObject({ uncertain: false });
});
it('rejects an unreadable successful save response instead of reporting success', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: true, status: 200, text: async () => '<html>gateway</html>' }));
  const { createAgentApi } = await import('./api.js');
  await expect(createAgentApi(makeAuth())('/previews/id/submit', 'POST', {})).rejects.toMatchObject({ code: 'RESPONSE_UNREADABLE', uncertain: true });
});
it('accepts an empty 204 delete response', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: true, status: 204, text: async () => '' }));
  const { createAgentApi } = await import('./api.js');
  expect(await createAgentApi(makeAuth())('/conversations/id', 'DELETE')).toBeNull();
});
it('reports body transfer failure as an uncertain write', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: true, status: 200, text: async () => { throw new TypeError(); } }));
  const { createAgentApi } = await import('./api.js');
  await expect(createAgentApi(makeAuth())('/previews/id/submit', 'POST', {})).rejects.toMatchObject({ code: 'RESPONSE_UNREADABLE', uncertain: true });
});
it('gives a useful rate-limit message without retrying', async () => {
  const fetch = vi.fn().mockResolvedValue(reply(429)); vi.stubGlobal('fetch', fetch);
  const { createAgentApi } = await import('./api.js');
  await expect(createAgentApi(makeAuth())('/chat', 'POST', {})).rejects.toThrow('Biraz bekleyip yeniden deneyin');
  expect(fetch).toHaveBeenCalledOnce();
});

it('attaches an operation ID to definition submissions without retrying writes', async () => {
  vi.stubGlobal('fetch', vi.fn(async () => ({ ok: true, status: 202, text: async () => '{"requestId":"test"}' })));
  const { createAgentApi } = await import('./api.js');
  await createAgentApi(makeAuth())('/clients', 'POST', { code: 'NEW', name: 'New' });
  expect(fetch.mock.calls[0][1].headers['X-Operation-Id']).toMatch(/^[0-9a-f-]{36}$/);
  expect(fetch).toHaveBeenCalledTimes(1);
});
