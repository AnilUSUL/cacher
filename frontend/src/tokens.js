const EXPIRY_MARGIN_MS = 30_000;

function failure(message, status) {
  return Object.assign(new Error(message), { status });
}

// RPT and OAuth tokens stay in memory. Decoding exp is only for renewal scheduling;
// the backend remains responsible for JWT signature, issuer, audience and permissions.
function expiresAt(data, timeSkew = 0) {
  try {
    const part = data.access_token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
    const { exp } = JSON.parse(atob(part));
    if (!Number.isFinite(exp) || !Number.isFinite(data.expires_in) || data.expires_in <= 0) throw new Error();
    const expiry = Math.min(Date.now() + data.expires_in * 1000, (exp + timeSkew) * 1000);
    if (expiry <= Date.now()) throw new Error();
    return expiry;
  } catch { throw failure('Keycloak geçerli bir izin token’ı döndürmedi.', 502); }
}

export function createTokenManager({ client, config, audience, isActive, onSessionExpired, onRptChanged = () => {} }) {
  const endpoint = `${config.url.replace(/\/$/, '')}/realms/${encodeURIComponent(config.realm)}/protocol/openid-connect/token`;
  let cached;
  let refreshPromise;
  let rptPromise;
  let controller;
  let epoch = 0;

  function assertActive(generation) {
    if (!isActive() || generation !== epoch) throw failure('Oturum değişti. Lütfen yeniden giriş yapın.', 401);
  }
  function clearRpt() {
    if (cached) { cached = undefined; onRptChanged(); }
  }
  function reset() {
    epoch++;
    clearRpt();
    controller?.abort();
    controller = undefined;
    rptPromise = undefined;
    refreshPromise = undefined;
  }
  function refreshAccess(force = false) {
    const generation = epoch;
    try { assertActive(generation); } catch (error) { return Promise.reject(error); }
    if (!refreshPromise) {
      const task = (async () => {
        try {
          const refreshed = await client.updateToken(force ? -1 : 30);
          assertActive(generation);
          if (!client.token) throw new Error();
          if (refreshed) clearRpt();
          return client.token;
        } catch (error) {
          if (generation === epoch && isActive() && (error instanceof TypeError || error?.response?.status >= 500 || error?.response?.status === 429)) {
            clearRpt();
            throw failure('Oturum servisine ulaşılamadı. Bağlantınızı kontrol edip tekrar deneyin; çalışma alanınız bellekte korunuyor.', 503);
          }
          if (generation === epoch && isActive()) onSessionExpired();
          throw failure('Oturum yenilenemedi. Lütfen yeniden giriş yapın.', 401);
        }
      })();
      refreshPromise = task;
      void task.finally(() => { if (refreshPromise === task) refreshPromise = undefined; }).catch(() => {});
    }
    return refreshPromise;
  }
  async function requestRpt(generation) {
    let accessToken = await refreshAccess();
    assertActive(generation);
    if (cached && cached.expiresAt > Date.now() + EXPIRY_MARGIN_MS) return cached.token;
    clearRpt();
    const requestController = new AbortController();
    controller = requestController;
    const timeout = setTimeout(() => requestController.abort(), 15_000);
    try {
      // No permission filter: Keycloak returns the permissions this user is granted.
      const body = new URLSearchParams({
        grant_type: 'urn:ietf:params:oauth:grant-type:uma-ticket',
        audience, response_include_resource_name: 'true',
      });
      for (let attempt = 0; attempt < 2; attempt++) {
        assertActive(generation);
        let response;
        try {
          response = await fetch(endpoint, {
            method: 'POST', credentials: 'omit', cache: 'no-store', redirect: 'error',
            headers: { Authorization: `Bearer ${accessToken}`, 'Content-Type': 'application/x-www-form-urlencoded' },
            body, signal: requestController.signal,
          });
        } catch {
          assertActive(generation);
          throw failure('Keycloak izin servisine ulaşılamadı. Lütfen tekrar deneyin.', 503);
        }
        assertActive(generation);
        if (response.status === 401 && attempt === 0) {
          accessToken = await refreshAccess(true);
          continue;
        }
        if (response.status === 401) {
          onSessionExpired();
          throw failure('Oturum doğrulanamadı. Lütfen yeniden giriş yapın.', 401);
        }
        if (response.status === 403) throw failure('Bu uygulama için erişim izniniz bulunmuyor.', 403);
        if (!response.ok) throw failure('Keycloak izin token’ı alınamadı. Lütfen tekrar deneyin.', response.status);
        let data;
        try { data = await response.json(); }
        catch { throw failure('Keycloak geçerli bir izin token’ı döndürmedi.', 502); }
        assertActive(generation);
        cached = { token: data.access_token, expiresAt: expiresAt(data, client.timeSkew ?? 0) };
        onRptChanged();
        return cached.token;
      }
    } finally {
      clearTimeout(timeout);
      if (controller === requestController) controller = undefined;
    }
  }
  return {
    refreshAccess,
    reset,
    invalidateRpt(token) {
      // A late 401 for an older RPT must not discard a newer one.
      if (cached?.token === token) clearRpt();
    },
    getRpt() {
      if (!rptPromise) {
        const task = requestRpt(epoch);
        rptPromise = task;
        void task.finally(() => { if (rptPromise === task) rptPromise = undefined; }).catch(() => {});
      }
      return rptPromise;
    },
  };
}
