import { useEffect, useRef, useState } from 'react';
import { domains, operationAccess } from './permissions.js';
import { pretty } from './api.js';
import { sameJsonContent } from './jsonDiff.js';
import ChatPanel from './components/ChatPanel.jsx';
import CacheLookup from './components/CacheLookup.jsx';
import CacheEditor from './components/CacheEditor.jsx';
import ChangePreview from './components/ChangePreview.jsx';

const greeting = { kind: 'assistant', text: 'Yapmak istediğiniz işlemi kısaca anlatabilir misiniz?' };

export default function CacheWorkspace({ session, api, permissions, domain, visible = true, paused = false, embedded = false, searchMode = 'chat', cacheRevision = 0 }) {
  const actions = operationAccess(permissions);
  const access = { page: permissions?.pages?.[searchMode === 'chat' ? 'aiChat' : 'cacheOperations'] === true, ...actions };
  if (!access.page || !access.read) return <p role="alert">Bu alandaki kayıtları görüntüleme yetkiniz bulunmuyor.</p>;
  // Permission/domain changes discard old records, drafts and pending previews.
  return <Workspace key={JSON.stringify([domain, searchMode, permissions])} {...{ session, api, domain, permissions, visible, paused, embedded, searchMode, cacheRevision }} scopeAccess={access} />;
}

function Workspace({ session, api, domain, permissions, scopeAccess, visible, paused, embedded, searchMode, cacheRevision }) {
  const mounted = useRef(false);
  const conversation = useRef(null);
  const [conversationInvalid, setConversationInvalid] = useState(false);
  useEffect(() => { mounted.current = true; return () => { mounted.current = false; }; }, []);
  const [step, setCurrentStep] = useState('search');
  const [transitionDirection, setTransitionDirection] = useState(null);
  const currentStep = useRef('search');
  function setStep(next) {
    if (next === currentStep.current) return;
    const steps = ['search', 'edit', 'preview'];
    setTransitionDirection(steps.indexOf(next) > steps.indexOf(currentStep.current) ? 'forward' : 'backward');
    currentStep.current = next;
    setCurrentStep(next);
  }
  const stepPage = useRef(null);
  const [busy, setBusy] = useState(false);
  const inFlight = useRef(false);
  const [waitingForReply, setWaitingForReply] = useState(false);
  const [messages, setMessages] = useState([greeting]);
  const [message, setMessage] = useState('');
  const [lookupService, setLookupService] = useState('');
  const [lookupClient, setLookupClient] = useState('');
  const [lookupContent, setLookupContent] = useState('');
  const [records, setRecords] = useState([]);
  const [selected, setSelected] = useState(null);
  const [recordActions, setRecordActions] = useState({});
  const [selectedAction, setSelectedAction] = useState('VIEW');
  const allowedRecord = record => scopeAccess.read && Number.isSafeInteger(record?.id) && record.id > 0 && typeof record?.serviceCode === 'string' && !!record.serviceCode.trim() && typeof record?.clientCode === 'string' && !!record.clientCode.trim() && Number.isSafeInteger(record?.serviceUsageId) && record.serviceUsageId > 0;
  const sameScope = (a, b) => a?.clientCode === b?.clientCode && a?.serviceCode === b?.serviceCode && a?.serviceUsageId === b?.serviceUsageId;
  const canEditRecord = record => scopeAccess.update && !record.expired && recordActions[record.id] === 'UPDATE';
  const access = { ...scopeAccess, update: domain === 'OPERATIONS' ? !!selected && selectedAction === 'UPDATE' && scopeAccess.update : scopeAccess.update };
  const showUpdateSteps = searchMode === 'direct' ? scopeAccess.update : access.update;
  const [replacement, setReplacement] = useState('');
  const [reason, setReason] = useState('');
  const [pending, setPending] = useState(null);
  const [submissionUncertain, setSubmissionUncertain] = useState(false);
  const [staleRecord, setStaleRecord] = useState(false);
  const [notice, setNotice] = useState(null);
  const lastCacheRevision = useRef(cacheRevision);
  useEffect(() => {
    if (lastCacheRevision.current !== cacheRevision && selected && !submissionUncertain) {
      setPending(null); setSubmissionUncertain(false); setStaleRecord(true); setStep('edit');
      setNotice({ type: 'info', title: 'Cache verisi güncellendi', message: 'Bir talep onaylandı. Devam etmeden güncel kaydı yükleyin; taslağınız korunuyor.' });
    }
    lastCacheRevision.current = cacheRevision;
  }, [cacheRevision]);
  const noticeBox = useRef(null);
  const notify = (type, title, message, detail) => setNotice({ type, title, message, detail });

  useEffect(() => {
    if (visible && !paused && !notice) {
      stepPage.current?.focus({ preventScroll: true });
      window.scrollTo({ top: 0, left: 0, behavior: window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth' });
    }
  }, [step, visible, paused]);

  function goToStep(next) {
    if (busy || paused || (staleRecord && next !== 'search') || submissionUncertain) return;
    if (next === 'edit' && !selected) return;
    if (next === 'preview' && (!pending || !access.update)) return;
    setNotice(null);
    setStep(next);
  }

  useEffect(() => {
    if (!notice || !visible || paused) return;
    noticeBox.current?.focus({ preventScroll: true });
    const reducedMotion = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
    window.scrollTo({ top: 0, left: 0, behavior: reducedMotion ? 'instant' : 'smooth' });
  }, [notice, visible, paused]);

  async function run(action) {
    if (inFlight.current || !session || paused || !visible) return;
    inFlight.current = true;
    setNotice(null);
    setBusy(true);
    try { await action(); } catch (error) { if (mounted.current) notify('error', 'İşlem tamamlanamadı', error.message); }
    finally { inFlight.current = false; setBusy(false); }
  }
  function clearEditor() {
    setPending(null); setSelected(null); setReplacement(''); setReason(''); setSubmissionUncertain(false); setStaleRecord(false); setStep('search');
  }
  function searchCache(clientCode, serviceCode, requestContent) {
    run(async () => {
      try { if (JSON.parse(requestContent) === null) throw new Error(); }
      catch { throw new Error('Request body alanına geçerli, null olmayan bir JSON girin.'); }
      if (!scopeAccess.read) throw new Error('Bu servisi görüntüleme yetkiniz bulunmuyor.');
      clearEditor(); setRecords([]); setRecordActions({});
      const record = await api('/cache/search', 'POST', { clientCode, serviceCode, requestContent });
      if (!mounted.current) return;
      if (!record || !Number.isSafeInteger(record.id) || record.id <= 0 || !Number.isSafeInteger(record.version)
          || typeof record.content !== 'string' || record.clientCode !== clientCode || record.serviceCode !== serviceCode || !allowedRecord(record)) {
        throw new Error('Arama sonucu doğrulanamadı. Lütfen yeniden sorgulayın.');
      }
      const action = scopeAccess.update ? 'UPDATE' : 'VIEW';
      setSelected(record); setSelectedAction(action); setReplacement(pretty(record.content));
      setRecords([record]); setRecordActions({ [record.id]: action }); setStep('edit');
    });
  }
  async function select(id) {
    const nextAction = domain === 'OPERATIONS' ? (recordActions[id] === 'UPDATE' ? 'UPDATE' : 'VIEW') : (scopeAccess.update ? 'UPDATE' : 'VIEW');
    if (selected?.id === id && selectedAction === nextAction && staleRecord) { await loadLatestRecord(); return; }
    if (selected?.id === id && selectedAction === nextAction) {
      setStep('edit');
      if (selected.expired) { notify('error', 'Cache süresi dolmuş', 'Bu kayıt yalnızca görüntülenebilir; güncelleme yapılamaz.'); return; }
      notify('info', access.update ? 'Düzenlemeye devam edebilirsiniz' : 'Kaydı görüntüleyebilirsiniz',
        `${selected.serviceCode} · Kayıt #${id} seçili. ${access.update ? 'Mevcut taslağınız korunuyor.' : 'Bu kayda salt okunur erişiminiz var.'}`);
      return;
    }
    const record = await api(`/cache/${id}`);
    if (!mounted.current) return;
    if (!allowedRecord(record) || record.id !== id || !sameScope(record, records.find(item => item.id === id)) || !Number.isSafeInteger(record.version) || typeof record.content !== 'string') throw new Error('Kayıt yanıtı doğrulanamadı.');
    const canEdit = nextAction === 'UPDATE' && scopeAccess.update && !record.expired;
    setSelectedAction(canEdit ? 'UPDATE' : 'VIEW');
    setPending(null); setSelected(record); setReplacement(pretty(record.content)); setReason(''); setStaleRecord(false); setStep('edit');
    if (record.expired) notify('error', 'Cache süresi dolmuş', 'Bu kayıt yalnızca görüntülenebilir; güncelleme yapılamaz.');
    else if (!canEdit) notify('info', 'Kayıt görüntülemeye hazır', 'Kayıt görüntüleme modunda açıldı.');
    else notify('info', 'Kayıt düzenlemeye hazır', `${record.serviceCode} · Kayıt #${record.id} yüklendi.`, 'Yeni response (JSON) alanında değişikliklerinizi yapıp önizleyerek onaya gönderebilirsiniz.');
  }
  function send(event) {
    event.preventDefault();
    sendMessage(message);
  }
  function sendMessage(value) {
    const text = value.trim();
    if (!text || conversationInvalid) return;
    run(async () => {
      setWaitingForReply(true);
      try {
        if (!conversation.current) {
          const created = await api('/conversations', 'POST', { domain });
          if (!mounted.current) return;
          if (!created || typeof created.id !== 'string' || !/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(created.id) || created.domain !== domain) {
            throw new Error('Sohbet başlatılamadı. Lütfen tekrar deneyin.');
          }
          conversation.current = created.id;
        }
        setMessage('');
        setMessages(items => [...items, { kind: 'human', text }]);
        const reply = await api('/chat', 'POST', { conversationId: conversation.current, message: text });
        if (!mounted.current) return;
        if (!reply || typeof reply.message !== 'string' || !Array.isArray(reply.records)) throw new Error('Sohbet yanıtı okunamadı. Lütfen tekrar deneyin.');
        setMessages(items => [...items, { kind: 'assistant', text: reply.message }]);
        setRecords(reply.records.filter(allowedRecord));
        setRecordActions(reply.recordActions ?? {});
      } catch (error) {
        if (!mounted.current) return;
        setMessage(text);
        if (['CONVERSATION_NOT_FOUND', 'CONVERSATION_EXPIRED', 'CONVERSATION_INVALID', 'CONVERSATION_LIMIT', 'CONVERSATION_CHANGED'].includes(error.code)) {
          setConversationInvalid(true);
          throw new Error('Bu sohbetle devam edilemiyor. “Yeni sohbet” düğmesiyle yeniden başlayın.');
        }
        throw error;
      } finally { if (mounted.current) setWaitingForReply(false); }
    });
  }
  function resetConversation() {
    run(async () => {
      if (conversation.current) {
        try { await api(`/conversations/${conversation.current}`, 'DELETE'); }
        catch (error) { if (error.code !== 'CONVERSATION_NOT_FOUND') throw error; }
      }
      if (!mounted.current) return;
      conversation.current = null; setConversationInvalid(false);
      setMessages([greeting]); setRecords([]); setRecordActions({}); setMessage(''); clearEditor();
      notify('info', 'Yeni sohbet hazır', 'Yeni bir kayıt arayabilirsiniz.');
    });
  }
  function handleEditError(error) {
    if (error.code === 'CACHE_EXPIRED') {
      setSelected(current => current ? { ...current, expired: true } : current);
      setPending(null); setSubmissionUncertain(false); setStaleRecord(false); setStep('edit');
      notify('error', 'Cache süresi dolmuş', error.message, 'Taslağınız ve gerekçeniz korunuyor. Süresi dolan kayıt düzenlemeye kapatıldı.');
      return true;
    }
    if (['CHANGE_EXPIRED', 'CHANGE_NOT_FOUND'].includes(error.code)) {
      setPending(null); setSubmissionUncertain(false); setStep('edit');
      notify('error', 'Önizlemeyi yeniden hazırlayın', 'Önizleme artık geçerli değil. Taslağınız korunuyor; tekrar karşılaştırıp onaya gönderin.');
      return true;
    }
    if (['CACHE_CHANGED', 'CACHE_NOT_FOUND', 'CHANGE_STALE'].includes(error.code)) {
      setPending(null); setSubmissionUncertain(false); setStaleRecord(true); setStep('edit');
      notify('error', 'Güncel kaydı kontrol edin', error.message,
        'Taslağınız ve gerekçeniz korunuyor. Güncel kaydı yükleyip taslağınızla karşılaştırdıktan sonra yeniden onaya gönderin.');
      return true;
    }
    return false;
  }
  function reloadLatest() { run(loadLatestRecord); }
  async function loadLatestRecord() {
    const latest = await api(`/cache/${selected.id}`);
    if (!mounted.current) return;
    if (!allowedRecord(latest) || !sameScope(latest, selected)) throw new Error('Bu kayıt seçili client ve servis kullanımına ait değil. Yeniden sorgulayın.');
    setSelected(latest); setStaleRecord(false); setPending(null); setStep('edit');
    setRecords(items => items.map(item => item.id === latest.id ? latest : item));
    if (latest.expired) { notify('error', 'Cache süresi dolmuş', 'Bu kayıt yalnızca görüntülenebilir. Taslağınız ve gerekçeniz korunuyor.'); return; }
    notify('info', 'Güncel kayıt yüklendi', 'Taslağınız değiştirilmedi. Güncel response ile karşılaştırıp yeni bir önizleme hazırlayın.');
  }
  function preview(event) {
    event.preventDefault();
    if (!access.update || selected?.expired || staleRecord || submissionUncertain) return;
    run(async () => {
      setPending(null);
      try {
        if (JSON.parse(replacement) === null) throw new Error();
      } catch { throw new Error('Yeni response alanına geçerli ve null olmayan bir JSON girin.'); }
      if (sameJsonContent(selected.content, replacement)) {
        notify('error', 'Kaydedilecek bir değişiklik bulunamadı',
          `${selected.serviceCode} · Kayıt #${selected.id} için yeni içerik mevcut kayıtla aynı. Herhangi bir güncelleme yapılmadı.`,
          'Response içeriğini değiştirip yeniden önizleyin. Boşluk ve alan sırası farkları değişiklik sayılmaz.');
        return;
      }
      if (!reason.trim()) throw new Error('Değişiklik gerekçesini girin.');
      let value;
      try { value = await api('/previews', 'POST', { cacheId: selected.id, version: selected.version, response: replacement, reason }); }
      catch (error) { if (mounted.current && handleEditError(error)) return; throw error; }
      if (!mounted.current) return;
      setPending(value); setStep('preview');
    });
  }
  function confirm() {
    if (!pending || !access.update || selected?.expired) return;
    run(async () => {
      let result;
      try {
        result = await api(`/previews/${pending.id}/submit`, 'POST');
        if (!result || result.request?.id !== pending.id || result.request?.cacheId !== selected.id
          || result.request?.status !== 'PENDING_APPROVAL' || !Number.isFinite(Date.parse(result.request?.submittedAt))) {
          throw Object.assign(new Error('Gönderim yanıtı doğrulanamadı.'), { uncertain: true });
        }
      } catch (error) {
        if (!mounted.current) return;
        if (handleEditError(error)) return;
        if (error.code === 'CHANGE_NOT_PENDING') {
          setPending(null); setSubmissionUncertain(false); setStep('edit');
          notify('info', 'Talebin durumu değişti', 'Onaylar ekranından mevcut talebi kontrol edin.');
          return;
        }
        if (error.uncertain || submissionUncertain) {
          setSubmissionUncertain(true);
          notify('error', 'Gönderim sonucu doğrulanamadı',
            'Talep sunucuya ulaşmış olabilir. Aynı talebi yeniden gönderin veya Onaylar ekranında kontrol edin.',
            'Yeniden deneme aynı talep kimliğini kullanır; ikinci bir talep oluşturmaz ve süreyi uzatmaz.');
          return;
        }
        throw error;
      }
      if (!mounted.current) return;
      if (searchMode === 'direct') {
        clearEditor();
        setLookupClient(''); setLookupService(''); setLookupContent('');
        setRecords([]); setRecordActions({}); setSelectedAction('VIEW');
      } else {
        setSubmissionUncertain(false); setPending(null); setStep('edit');
      }
      notify('success', 'Talep onaya gönderildi',
        `${selected.serviceCode} · Kayıt #${selected.id} için değişiklik talebiniz oluşturuldu. Cache henüz değiştirilmedi.`,
        'Durumu Onaylar ekranından takip edebilirsiniz. Başka bir yetkili kullanıcı onayladığında değişiklik uygulanır.');
    });
  }
  const disabled = busy || !session || paused;
  const Container = embedded ? 'section' : 'main';
  const processOptions = domain === 'OPERATIONS' ? [] : [`${domains.find(item => item.id === domain).title} ${access.update ? 'güncelleme' : 'görüntüleme'}`];
  if (!visible) return null;
  return <>
    {!embedded && <header><div><span className="brand"><svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" aria-hidden="true"><path d="m12 3 9 5-9 5-9-5 9-5Zm-9 9 9 5 9-5M3 16l9 5 9-5" /></svg>CACHER</span><h1>Cache Operasyonları</h1></div><div className="header-meta"><span className="activity" role="status">{busy && <><span className="activity-spinner" aria-hidden="true" />{session ? 'İşleniyor…' : 'Bağlanıyor…'}</>}</span><span id="user">{session?.username ?? 'Oturum bekleniyor'}</span></div></header>}
    {notice && <div className={`save-success ${notice.type === 'error' ? 'save-warning' : notice.type === 'info' ? 'notice-info' : ''}`} ref={noticeBox} tabIndex={-1} role={notice.type === 'error' ? 'alert' : 'status'} aria-live={notice.type === 'error' ? 'assertive' : 'polite'} aria-atomic="true">
      <span className="save-success-icon" aria-hidden="true">{notice.type === 'error' ? '!' : notice.type === 'info' ? 'i' : '✓'}</span>
      <div className="save-success-copy"><h2>{notice.title}</h2>
        {notice.message && <p>{notice.message}</p>}
        {notice.detail && <p>{notice.detail}</p>}
        {staleRecord && <button type="button" className="secondary" disabled={disabled} onClick={reloadLatest}>Güncel kaydı yükle</button>}
      </div>
      {!staleRecord && !submissionUncertain && <button type="button" className="save-success-close" aria-label="Bildirimi kapat" onClick={() => setNotice(null)}>×</button>}
    </div>}
    <Container aria-busy={busy} data-step={step}>
      <div className={`panel workspace-panel ${searchMode === 'chat' ? 'chat-workspace' : ''}`}
        role="region" aria-label={searchMode === 'direct' ? 'Okuma/Güncelleme' : 'AI Sohbet'}>
      <div className="title workspace-panel-heading">
        <h1 className="workspace-panel-title">{searchMode === 'direct' ? 'Okuma/Güncelleme' : 'AI Sohbet'}</h1>
        {searchMode === 'chat' && step === 'search' && <button type="button" className="secondary" disabled={disabled} onClick={resetConversation}>Yeni sohbet</button>}
      </div>
      {searchMode === 'chat' && <p className="intro"><strong>Test ekibinin UAT senaryolarını doğal dilden çalıştırılabilir test verisine dönüştürmesi</strong>. Özellikle farklı dış servislerin JSON yapılarını bilmek ve iç içe alanları elle düzenlemek zaman alıyorsa, mevcut self-service araca doğrudan değer katabilir.</p>}
      {searchMode !== 'direct' && domain !== 'OPERATIONS' && <p className="intro">{access.update ? 'Kaydı yazışarak bulun, güncelleyin, karşılaştırın ve onaya gönderin.' : 'Kaydı yazışarak bulun ve görüntüleyin. Bu alanda salt okunur erişiminiz var.'}</p>}
      {searchMode === 'direct' && <nav className="flow-steps" aria-label="İşlem adımları" style={{ '--step-count': showUpdateSteps ? 3 : 2 }}>
        <ol>{[
          { id: 'search', title: 'Arama' },
          { id: 'edit', title: showUpdateSteps ? 'Düzenle' : 'Görüntüleme' },
          { id: 'preview', title: searchMode === 'direct' ? 'Karşılaştır ve Gönder' : 'Karşılaştır ve gönder' }
        ].filter(item => item.id !== 'preview' || showUpdateSteps).map((item, index) => <li key={item.id}
          data-state={step === item.id ? 'current' : index < ['search', 'edit', 'preview'].indexOf(step) ? 'complete' : 'upcoming'}>
          <button type="button" aria-current={step === item.id ? 'step' : undefined}
            disabled={disabled || (staleRecord && item.id !== 'search') || submissionUncertain || (item.id === 'edit' && !selected) || (item.id === 'preview' && !pending)}
            onClick={() => goToStep(item.id)}>
            <span className="step-marker" aria-hidden="true">
              {index < ['search', 'edit', 'preview'].indexOf(step) ? '✓' : index + 1}
            </span>
            <strong>{item.title}</strong>
          </button>
        </li>)}</ol>
      </nav>}
      {searchMode === 'chat' && step !== 'search' && <button type="button" className="secondary chat-back"
        disabled={disabled || submissionUncertain || (staleRecord && step === 'preview')}
        onClick={() => goToStep(step === 'preview' ? 'edit' : 'search')}>
        {step === 'preview' ? '← Düzenlemeye dön' : '← Sohbete dön'}
      </button>}
      <div key={step} className="flow-page" data-direction={transitionDirection} ref={stepPage} tabIndex={-1} role="region" aria-label={step === 'search' ? 'Arama' : step === 'edit' ? (access.update ? 'Kaydı düzenle' : 'Görüntüleme') : 'Karşılaştır ve gönder'}>
        {step === 'search' && <>
        {searchMode === 'direct' ? <CacheLookup api={api} permissions={permissions} disabled={disabled} onSearch={searchCache}
          clientCode={lookupClient} onClientCode={setLookupClient} serviceCode={lookupService} onServiceCode={setLookupService} requestContent={lookupContent} onRequestContent={setLookupContent} />
          : <ChatPanel processOptions={processOptions} canUpdate={access.update} canEditRecord={canEditRecord} {...{ messages, records, message, setMessage, disabled, waitingForReply }} onSend={send} onChooseProcess={sendMessage} onSelect={id => run(() => select(id))} conversationInvalid={conversationInvalid} />}
        </>}
        {step === 'edit' && <>
        <CacheEditor expired={selected?.expired === true} canUpdate={access.update} canUpdatePermission={scopeAccess.update} {...{ selected, replacement, reason }} refreshRequired={staleRecord} disabled={disabled || staleRecord} onPreview={preview} onReplacement={value => { setReplacement(value); setPending(null); setNotice(current => current?.type === 'error' ? null : current); }} onReason={value => { setReason(value); setPending(null); setNotice(current => current?.type === 'error' ? null : current); }} />
        </>}
      {step === 'preview' && access.update && pending && <ChangePreview uncertain={submissionUncertain} canUpdate={access.update} {...{ pending, disabled }} onConfirm={confirm} />}
      </div>
      </div>
    </Container>
  </>;
}
