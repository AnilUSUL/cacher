import { getAuth } from './auth.js';

const localHostname = window.location.hostname === '127.0.0.1' ? '127.0.0.1' : 'localhost';
const backendUrl = (import.meta.env.VITE_API_BASE_URL || `http://${localHostname}:8080`).replace(/\/$/, '');

export function createAgentApi(auth = getAuth()) {
  return async (path, method = 'GET', body) => {
    const operationId = method !== 'GET' && /^\/(clients|external-services|service-usages|request-patterns|response-patterns)([/?]|$)/.test(path) ? crypto.randomUUID() : null;
    let token = await auth.getRpt();
    for (let attempt = 0; attempt < 2; attempt++) {
      let response;
      try { response = await fetch(`${backendUrl}/api/v1/agent${path}`, {
        method, headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}`, ...(operationId ? { 'X-Operation-Id': operationId } : {}) },
        credentials: 'omit', cache: 'no-store', redirect: 'error',
        body: body === undefined ? undefined : JSON.stringify(body),
      }); } catch {
        throw Object.assign(new Error('Sunucuya ulaşılamadı. Bağlantınızı kontrol edip tekrar deneyin.'), { code: 'NETWORK_ERROR', uncertain: method !== 'GET' });
      }
      if (response.status === 401) {
        auth.invalidateRpt(token);
        // Only retry reads. A write is never automatically replayed.
        if (method === 'GET' && attempt === 0) { token = await auth.getRpt(); continue; }
        if (attempt === 1) auth.expireSession();
      }
      if (response.status === 403 && !['/session', '/permissions'].includes(path)) auth.invalidateRpt(token);
      let text;
      try { text = await response.text(); }
      catch { throw Object.assign(new Error('Sunucu yanıtı alınamadı. Lütfen tekrar deneyin.'), { code: 'RESPONSE_UNREADABLE', uncertain: method !== 'GET' }); }
      let data;
      try { data = text ? JSON.parse(text) : null; } catch { data = null; }
      if (response.ok && response.status !== 204 && data === null) {
        throw Object.assign(new Error('Sunucu yanıtı okunamadı. Lütfen tekrar deneyin.'), { code: 'RESPONSE_UNREADABLE', uncertain: method !== 'GET' });
      }
      if (!response.ok) {
        const message = response.status === 401 ? 'Oturum doğrulanamadı. Lütfen işlemi yeniden deneyin veya tekrar giriş yapın.'
          : response.status === 403 ? 'Bu işlemi yapmak için yetkiniz bulunmuyor.'
          : response.status === 429 ? 'Çok fazla istek gönderildi. Biraz bekleyip yeniden deneyin.'
            : data?.detail || `İstek tamamlanamadı (HTTP ${response.status}).`;
        throw Object.assign(new Error(message), { status: response.status, code: data?.code, uncertain: method !== 'GET' && response.status >= 500 });
      }
      return data;
    }
  };
}

export function pretty(text) {
  try { return JSON.stringify(JSON.parse(text), null, 2); } catch { return text; }
}
