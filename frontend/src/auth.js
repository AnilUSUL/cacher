import Keycloak from 'keycloak-js';
import { createTokenManager } from './tokens.js';

export const SESSION_ENDED_MESSAGE = 'Oturumunuz sona erdi';

export const keycloakConfig = {
  url: import.meta.env.VITE_KEYCLOAK_URL || 'http://localhost:8180',
  realm: import.meta.env.VITE_KEYCLOAK_REALM || 'cacher',
  clientId: import.meta.env.VITE_KEYCLOAK_CLIENT_ID || 'cacher-web',
};

// Tokens remain inside the adapter; UI subscribers receive only session metadata.
export function createAuth(client, redirectUri = `${window.location.origin}${import.meta.env.BASE_URL}`, config = keycloakConfig) {
  let state = { status: 'loading', username: null, error: null };
  let initialization;
  let accessRevision = 0;
  const accessListeners = new Set();
  let navigating = false;
  const listeners = new Set();
  const publish = value => {
    state = value;
    listeners.forEach(listener => listener());
  };
  const session = () => ({
    status: client.authenticated ? 'authenticated' : 'anonymous',
    username: client.authenticated ? (client.tokenParsed?.preferred_username || 'Kullanıcı') : null,
    error: null,
  });
  function expireSession() {
    tokens.reset();
    client.clearToken();
    publish({ status: 'anonymous', username: null, error: SESSION_ENDED_MESSAGE });
  }
  const tokens = createTokenManager({
    client, config, audience: import.meta.env.VITE_KEYCLOAK_AUDIENCE || 'cacher-api',
    isActive: () => client.authenticated && !navigating,
    onSessionExpired: expireSession,
    onRptChanged: () => { accessRevision++; accessListeners.forEach(listener => listener()); },
  });
  client.onAuthLogout = () => { tokens.reset(); publish({ ...session(), error: navigating ? null : SESSION_ENDED_MESSAGE }); };
  client.onTokenExpired = () => { void tokens.refreshAccess().catch(() => {}); };
  async function navigate(action, error) {
    if (navigating) return;
    navigating = true;
    tokens.reset();
    publish({ ...state, status: 'redirecting', error: null });
    try { await action(); }
    catch { publish({ ...session(), error }); }
    finally { navigating = false; }
  }
  return {
    getAccessRevision: () => accessRevision,
    subscribeAccess(listener) { accessListeners.add(listener); return () => accessListeners.delete(listener); },
    getRpt: tokens.getRpt,
    invalidateRpt: tokens.invalidateRpt,
    expireSession,
    subscribe(listener) { listeners.add(listener); return () => listeners.delete(listener); },
    getSnapshot: () => state,
    initialize() {
      // The adapter cannot be initialized twice, including React remounts.
      initialization ??= Promise.resolve().then(() => client.init({
        onLoad: 'check-sso', flow: 'standard', pkceMethod: 'S256',
        checkLoginIframe: false, redirectUri,
      })).then(() => publish(session())).catch(() => publish({
        status: 'error', username: null,
        error: 'Kimlik doğrulama bağlantısı kurulamadı. Keycloak adresini ve istemci ayarlarını kontrol edip yeniden deneyin.',
      }));
      return initialization;
    },
    login: () => navigate(() => client.login({ redirectUri, idpHint: import.meta.env.VITE_KEYCLOAK_IDP_HINT || 'mock-adfs' }), 'Giriş sayfası açılamadı. Lütfen tekrar deneyin.'),
    // Keep the ID token until the adapter builds its logout request (id_token_hint).
    logout: () => navigate(() => client.logout({ redirectUri }), 'Çıkış yapılamadı. Lütfen tekrar deneyin.'),
  };
}

let instance;
export function getAuth() {
  instance ??= createAuth(new Keycloak(keycloakConfig));
  return instance;
}
