import { useCallback, useEffect, useMemo, useRef, useState, useSyncExternalStore } from 'react';
import Notice from './components/Notice.jsx';
import CacheWorkspace from './CacheWorkspace.jsx';
import ApprovalWorkspace from './ApprovalWorkspace.jsx';
import StalenessWorkspace from './StalenessWorkspace.jsx';
import ClientWorkspace from './ClientWorkspace.jsx';
import ExternalServiceWorkspace from './ExternalServiceWorkspace.jsx';
import RequestPatternWorkspace from './RequestPatternWorkspace.jsx';
import ResponsePatternWorkspace from './ResponsePatternWorkspace.jsx';
import CacheWizardWorkspace from './CacheWizardWorkspace.jsx';
import Sidebar, { plannedMenus } from './components/Sidebar.jsx';
import { createAgentApi } from './api.js';
import { menuAccess, verifiedPermissions, verifiedSession } from './permissions.js';
import { confirmDiscardChanges } from './unsavedChanges.js';

export default function AuthorizedApp({ auth }) {
  const revision = useSyncExternalStore(auth.subscribeAccess, auth.getAccessRevision);
  const api = useMemo(() => createAgentApi(auth), [auth]);
  const [attempt, setAttempt] = useState(0);
  const [result, setResult] = useState(null);
  const [accepted, setAccepted] = useState(null);
  const previousAccess = useRef(null);
  const [accessChanged, setAccessChanged] = useState(false);
  const [activeMenu, setActiveMenu] = useState('ai');
  const [cacheRevision, setCacheRevision] = useState(0);
  const definitionChanges = useRef({ dirty: false, busy: false });
  const onEditingChange = useCallback(value => { definitionChanges.current = value; }, []);
  const canLeave = () => !definitionChanges.current.busy && (!definitionChanges.current.dirty || confirmDiscardChanges());
  useEffect(() => {
    let active = true;
    const load = async () => {
      try {
        await auth.getRpt();
        if (!active) return;
        const [session, value] = await Promise.all([api('/session'), api('/permissions')]);
        const permissions = verifiedPermissions(value), identity = verifiedSession(session);
        if (active) {
          const next = { revision, attempt, session: identity, permissions };
          const signature = JSON.stringify(permissions), owner = JSON.stringify([identity.issuer, identity.subject]);
          if (previousAccess.current?.owner === owner && previousAccess.current.signature !== signature) setAccessChanged(true);
          previousAccess.current = { owner, signature };
          const available = menuAccess(permissions);
          setActiveMenu(menu => available[menu] || (plannedMenus[menu] && Object.values(available).some(Boolean)) ? menu : ['ai', 'cache', 'approvals'].find(key => available[key]) ?? 'ai');
          setResult(next); setAccepted(next);
        }
      } catch (error) {
        if (active) setResult({ revision, attempt, error: error.message });
      }
    };
    void load();
    return () => { active = false; };
  }, [auth, api, revision, attempt]);
  // Hide old permissions immediately while a refreshed RPT is being verified.
  const current = result?.revision === revision && result?.attempt === attempt ? result : null;
  const available = menuAccess(current?.permissions);
  const acceptedMenus = menuAccess(accepted?.permissions);
  const ready = !!current && !current.error;
  const ownerKey = accepted && JSON.stringify([accepted.session.issuer, accepted.session.subject, accepted.permissions]);
  return <div className="app-layout">
    <Sidebar active={activeMenu} onNavigate={menu => { if (menu !== activeMenu && canLeave()) setActiveMenu(menu); }} onLogout={() => { if (canLeave()) void auth.logout(); }} available={available} disabled={!ready}
      username={current?.session?.username ?? auth.getSnapshot?.()?.username} />
    <div className="app-content">
      <main aria-busy={!current}>
        {!current ? <p className="activity" role="status"><span className="activity-spinner" aria-hidden="true" />Oturum ve erişim izinleri doğrulanıyor…</p>
          : current.error ? <Notice title="Erişim hazırlanamadı" message={current.error}>
            <button className="secondary" onClick={() => setAttempt(value => value + 1)}>Tekrar dene</button>
          </Notice> : !Object.values(available).some(Boolean) ? <section className="panel"><h2>Erişim yetkisi bulunamadı</h2><p role="status">Görüntüleyebileceğiniz bir sayfa bulunmuyor. Yetkileriniz için yöneticinizle iletişime geçin.</p></section> : null}
        {ready && accessChanged && <Notice type="info" title="Erişim yetkileriniz güncellendi"
          message="Yapabileceğiniz işlemler değişti. Önceki sohbet ve düzenleme bilgileri temizlendi. Gönderilmiş talepleriniz sunucuda korunur."
          onDismiss={() => setAccessChanged(false)} />}
        {/* Keep drafts mounted during RPT verification; identity or permission changes reset them via ownerKey. */}
        {accepted && <div hidden={!ready} inert={!ready}>
          {activeMenu === 'responseRules' && accepted.permissions.operations.read && <ResponsePatternWorkspace key={ownerKey} api={api} permissions={accepted.permissions} onEditingChange={onEditingChange} />}
          {activeMenu === 'requestRules' && accepted.permissions.operations.read && <RequestPatternWorkspace key={ownerKey} api={api} permissions={accepted.permissions} onEditingChange={onEditingChange} />}
          {activeMenu === 'services' && accepted.permissions.operations.read && <ExternalServiceWorkspace key={ownerKey} api={api} permissions={accepted.permissions} onEditingChange={onEditingChange} />}
          {activeMenu === 'clients' && accepted.permissions.operations.read && <ClientWorkspace key={ownerKey} api={api} permissions={accepted.permissions} onEditingChange={onEditingChange} />}
          {activeMenu === 'staleness' && accepted.permissions.operations.read && <StalenessWorkspace key={ownerKey} api={api} permissions={accepted.permissions} onEditingChange={onEditingChange} />}
          {activeMenu === 'wizard' && accepted.permissions.operations.read && <CacheWizardWorkspace key={ownerKey} api={api} permissions={accepted.permissions} onEditingChange={onEditingChange} />}
        </div>}
        {ready && Object.values(available).some(Boolean) && !['staleness', 'clients', 'services', 'requestRules', 'responseRules', 'wizard'].includes(activeMenu) && plannedMenus[activeMenu] && <section className="panel" aria-labelledby="planned-page-title">
          <h2 id="planned-page-title">{plannedMenus[activeMenu]}</h2>
          <p className="hint">Bu bölümün içeriği henüz tanımlanmadı.</p>
        </section>}
        {accepted && ['ai', 'cache'].filter(menu => acceptedMenus[menu]).map(menu =>
          <CacheWorkspace key={`${ownerKey}:${menu}`} domain="OPERATIONS" permissions={accepted.permissions}
            session={accepted.session} api={api} cacheRevision={cacheRevision} searchMode={menu === 'cache' ? 'direct' : 'chat'}
            visible={ready && activeMenu === menu} paused={!ready || activeMenu !== menu} embedded />)}
        {acceptedMenus.approvals && <ApprovalWorkspace key={`${ownerKey}:approvals`} permissions={accepted.permissions}
          session={accepted.session} api={api} visible={ready && activeMenu === 'approvals'} paused={!ready || activeMenu !== 'approvals'}
          onCacheChanged={() => setCacheRevision(value => value + 1)} />}
      </main>
    </div>
  </div>;
}
