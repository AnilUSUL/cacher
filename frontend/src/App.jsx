import { useEffect, useSyncExternalStore } from 'react';
import { getAuth, SESSION_ENDED_MESSAGE } from './auth.js';
import Notice from './components/Notice.jsx';
import AuthorizedApp from './AuthorizedApp.jsx';

export default function App({ auth = getAuth() }) {
  const session = useSyncExternalStore(auth.subscribe, auth.getSnapshot);
  useEffect(() => { void auth.initialize(); }, [auth]);
  const busy = session.status === 'loading' || session.status === 'redirecting';
  const authenticated = session.status === 'authenticated';
  const noticeTitle = session.error === SESSION_ENDED_MESSAGE ? undefined : 'Oturum bilgisi';

  if (authenticated) return <>
    {session.error && <Notice title={noticeTitle} message={session.error} />}
    <AuthorizedApp auth={auth} />
  </>;

  return <main className="auth-page" aria-busy={busy}>
    <section className="auth-card" aria-labelledby="auth-title">
      <div className="auth-brand">
        <span className="auth-mark" aria-hidden="true"><svg viewBox="0 0 32 32" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinejoin="round">
          <path d="m16 4 12 6-12 6-12-6 12-6ZM4 16l12 6 12-6M4 22l12 6 12-6" />
        </svg></span>
        <span>CACHER</span>
      </div>
      <h1 id="auth-title">Cache Operasyonları</h1>
      <p className="auth-description">Devam etmek için hesabınızla giriş yapın.</p>
      {session.error && <Notice title={noticeTitle} message={session.error} />}
      <div className="auth-action">
        {busy ? <p className="activity" role="status"><span className="activity-spinner" aria-hidden="true" />
          {session.status === 'loading' ? 'Oturum kontrol ediliyor…' : 'Yönlendiriliyorsunuz…'}
        </p> : session.status === 'error' ? <button onClick={() => window.location.reload()}>Tekrar dene</button>
          : <button onClick={() => void auth.login()}>Giriş yap<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M5 12h14m-6-6 6 6-6 6" /></svg></button>}
      </div>
    </section>
  </main>;
}
