import { verifySubmission } from './operationTypes.js';
import { useEffect, useRef, useState } from 'react';
import Notice from './components/Notice.jsx';
import IconActionButton from './components/IconActionButton.jsx';
import { operationAccess } from './permissions.js';

const steps = ['Client', 'Dış Servis', 'Bayatlama', 'İstek Şablonu', 'Yanıt Şablonu', 'Özet ve Onaya Gönder'];
const noChangesMessage = 'Oluşturmak istediğiniz tanım zaten mevcuttur, değişiklik yaparak tekrar deneyiniz';
const endpoints = ['/clients', '/external-services', '/service-usages', '/request-patterns', '/response-patterns'];
const keys = ['client', 'externalService', 'usage', 'requestPattern', 'responsePattern'];
const defaults = [() => ({ code: '', name: '' }), () => ({ code: '', name: '', url: '' }),
  () => ({ cacheSeconds: '', connectTimeout: '', socketTimeout: '' }), () => ({ itemPath: '' }),
  () => ({ itemPath: '', itemPathValues: [] })];
const empty = (index, mode = 'existing') => ({ mode, selected: null, create: defaults[index]() });
const initial = () => defaults.map((_, index) => empty(index));
const numberOrNull = value => value === '' || value == null ? null : Number(value);
const int = (value, max, optional = false) => (optional && value === '') || (value !== '' && Number.isSafeInteger(Number(value)) && Number(value) >= 0 && Number(value) <= max);

function pathError(path) {
  const parts = path.split('+').map(part => part.trim().replace(/^\$\./, ''));
  if (parts.some(part => !/^[\p{L}_][\p{L}\p{N}_-]*(\.[\p{L}_][\p{L}\p{N}_-]*)*$/u.test(part)) || new Set(parts).size !== parts.length)
    return 'Item Path, + ile ayrılmış farklı alan adları veya noktalı alan yolları içermelidir.';
  return null;
}
function validation(index, choice) {
  if (choice.mode === 'existing') return choice.selected ? null : index >= 3 ? 'Devam etmek için en az bir şablon seçin.' : 'Devam etmek için mevcut bir tanım seçin.';
  const value = choice.create;
  if (index < 2 && (!value.code.trim() || !value.name.trim())) return 'Code ve Name alanlarını doldurun.';
  if (index === 1) {
    try {
      const url = new URL(value.url.trim());
      if (!['http:', 'https:'].includes(url.protocol) || !url.hostname || url.username || url.password || url.hash || url.port === '0') throw new Error();
    } catch { return 'Geçerli bir http:// veya https:// servis URL’i girin.'; }
  }
  if (index === 2 && (!int(value.cacheSeconds, 3153600000) || !int(value.connectTimeout, 2147483647, true) || !int(value.socketTimeout, 2147483647, true)))
    return 'Cache süresi ve timeout alanlarına geçerli, negatif olmayan tam sayılar girin.';
  if (index >= 3) {
    const error = pathError(value.itemPath);
    if (error) return error;
    if (index === 4 && value.itemPathValues.some(tuple => tuple.split('|').length !== value.itemPath.split('+').length))
      return 'Her Item Path Value satırındaki | ile ayrılan değer sayısı, Item Path alan sayısıyla eşleşmelidir.';
  }
  return null;
}
const clean = (index, value) => Object.fromEntries(Object.keys(defaults[index]()).map(key => [key,
  index === 2 ? numberOrNull(value[key]) : typeof value[key] === 'string' ? value[key].trim() : value[key] ?? defaults[index]()[key]]));
function payload(choices, operationId, staged = []) {
  const changes = Object.fromEntries(['clients','externalServices','usages','requestPatterns','responsePatterns'].map((key,index) => [key,
    (staged[index] ?? []).map(change => ({ ...(change.original ? { existing: { id: change.original.id, version: change.original.version } } : { draftKey: change.key }),
      value: clean(index, change.value) }))]));
  return { operationId, ...Object.fromEntries(choices.map((choice, index) => [keys[index], choice.mode === 'existing'
    ? choice.selected._draftKey ? { draftKey: choice.selected._draftKey } : { existing: { id: choice.selected.id, version: choice.selected.version } }
    : { create: clean(index, choice.create) }])), ...(staged.some(group => group.length) ? { changes } : {}) };
}
const rowKey = row => row._draftKey ?? `id:${row.id}`;
const rowLabel = row => row.code ?? row.itemPath ?? `Bayatlama #${row.id}`;
const choiceKey = choice => choice.mode === 'existing' ? choice.selected ? rowKey(choice.selected) : null : 'new';
const savedChoice = choice => choice.mode === 'existing' && !!choice.selected && !choice.selected._draftKey;
const actionLabel = change => change.original ? 'Güncellenecek' : 'Eklenecek';
const draftRow = change => ({ ...(change.original ?? { id: `draft:${change.key}`, _draftKey: change.key, version: 0 }), ...change.value });

function details(index, row) {
  if (index === 0) return [['Code', row.code], ['Name', row.name]];
  if (index === 1) return [['Code', row.code], ['Name', row.name], ['URL', row.url]];
  if (index === 2) return [['Cache Süresi (saniye)', row.cacheSeconds], ['Connection Timeout', row.connectTimeout], ['Socket Timeout', row.socketTimeout]];
  return [['Item Path', row.itemPath], ...(index === 4 ? [['Item Path Value', row.itemPathValues?.length ? row.itemPathValues.map(value => JSON.stringify(value)).join(' / ') : 'Değer kısıtı yok; alan kontrolü yapılır.']] : [])];
}
function Details({ index, row }) {
  return <dl className="wizard-details">{details(index, row).map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value === '' || value == null ? '—' : value}</dd></div>)}</dl>;
}

function ExistingPicker({ api, index, clientId, serviceId, selected, onSelect, staged, onStage, onUndo, onEditorChange, onError }) {
  const editable = index >= 2;
  const isPattern = index >= 3;
  const [filter, setFilter] = useState('');
  const [query, setQuery] = useState({ code: '', page: 0, revision: 0 });
  const [state, setState] = useState({ loading: true });
  const [editing, setEditing] = useState(null);
  useEffect(() => {
    let live = true;
    setState({ loading: true });
    const params = new URLSearchParams({ page: String(query.page) });
    if (index < 2 && query.code) params.set('code', query.code);
    if (index >= 2) { params.set('clientId', String(clientId)); params.set('externalServiceId', String(serviceId)); }
    api(`${endpoints[index]}?${params}`).then(data => {
      if (!Array.isArray(data?.content)) throw new Error('Tanımlar alınamadı. Tekrar deneyin.');
      if (live) setState({ data });
    }).catch(error => { if (live) setState({ error: error.message }); });
    return () => { live = false; };
  }, [api, index, clientId, serviceId, query]);
  const byKey = new Map(staged.map(change => [change.key, change]));
  const rows = [...staged.map(draftRow), ...(state.data?.content ?? []).filter(row => !byKey.has(rowKey(row)))];
  const emptyDefinitions = !state.loading && !state.error && state.data?.totalElements === 0 && !rows.length;
  const startEdit = row => {
    if (!editable || editing || (!row && !emptyDefinitions)) return;
    const key = row ? rowKey(row) : crypto.randomUUID();
    const previous = byKey.get(key);
    setEditing({ key, original: previous ? previous.original : row ?? null,
      value: row ? Object.fromEntries(Object.keys(defaults[index]()).map(field => [field, row[field] ?? defaults[index]()[field]])) : defaults[index]() });
    onEditorChange(true);
  };
  const closeEditor = () => { setEditing(null); onEditorChange(false); };
  const apply = () => {
    const error = validation(index, { mode: 'new', create: editing.value });
    if (error) { onError(error); return; }
    if (onStage([editing])) closeEditor();
  };
  return <div className="wizard-picker">
    <div className="wizard-picker-tools">
      {index < 2 && <label>Code ile filtrele<input value={filter} disabled={!!editing} onChange={event => setFilter(event.target.value)} maxLength={64}
        onKeyDown={event => { if (event.key === 'Enter') { event.preventDefault(); setQuery({ code: filter.trim(), page: 0, revision: query.revision + 1 }); } }} /></label>}
      <button type="button" className="secondary" disabled={!!editing || state.loading} onClick={() => setQuery({ code: filter.trim(), page: 0, revision: query.revision + 1 })}>{index < 2 ? 'Filtrele / Yenile' : 'Listeyi yenile'}</button>
    </div>
    {editable && <p className="hint">{index === 2 ? 'Bayatlama tanımı varsa düzenleyebilir, yoksa yeni tanım hazırlayabilirsiniz. Değişiklikler taslak olarak tutulur.' : 'Devam etmek için en az bir şablon seçin. Mevcut tanımı düzenleyebilir, tanım yoksa yeni bir şablon hazırlayabilirsiniz. İşlemler taslak olarak tutulur.'} Son adımda onaya gönderilir; onaylanınca uygulanır.</p>}
    {state.loading && <p role="status">Tanımlar yükleniyor…</p>}
    {state.error && <p role="alert">{state.error}</p>}
    <div className="request-table-scroll"><table className="request-table wizard-table" data-empty={isPattern && emptyDefinitions && !editing}><caption className="sr-only">{steps[index]} seçenekleri</caption>
      <thead><tr><th scope="col">Kullan</th>{details(index, {}).map(([label]) => <th scope="col" key={label}>{label}</th>)}
        {editable && <th scope="col">İşlemler</th>}
      </tr></thead>
      <tbody>
        {editing && <tr className="usage-edit-row"><td colSpan={details(index, {}).length + 2}>
          <div role="group" aria-label={editing.original ? 'Satır düzenle' : 'Yeni kayıt taslağı'}>
            <NewDefinition index={index} value={editing.value} onChange={value => setEditing(previous => ({ ...previous, value }))} />
            <div className="usage-actions"><button type="button" onClick={apply}>Tamam</button><button type="button" className="secondary" onClick={closeEditor}>Vazgeç</button></div>
          </div>
        </td></tr>}
        {rows.map(row => {
          const key = rowKey(row), change = byKey.get(key);
          return <tr key={key} data-selected={selected && rowKey(selected) === key} className={change ? 'wizard-row-changed' : ''}>
            <td><input type="radio" name="wizard-selection" aria-label={`Seç: ${rowLabel(row)} (${row._draftKey ? 'Yeni' : `#${row.id}`})`} disabled={!!editing}
              checked={!!selected && rowKey(selected) === key && selected.version === row.version} onChange={() => onSelect(row)} /></td>
            {details(index, row).map(([label, value]) => <td key={label}>{value ?? '—'}</td>)}
            {editable && <td><div className="usage-actions">{change && <span className="wizard-badge">{actionLabel(change)}</span>}
              <IconActionButton action="edit" disabled={!!editing} label={`Düzenle: ${rowLabel(row)}`} onClick={() => startEdit(row)} />
              {change && (index < 3 || change.original) && <button type="button" className="secondary" disabled={!!editing} aria-label={`İşlemi geri al: ${rowLabel(row)}`} onClick={() => onUndo(key)}>Geri al</button>}
            </div></td>}
          </tr>;
        })}
        {isPattern && emptyDefinitions && !editing && <tr className="wizard-empty-row"><td colSpan={details(index, {}).length + 2}>
          <div className="wizard-empty-state">
            <div role="status"><strong>Uygun tanım bulunamadı.</strong>
              <p>Seçilen Client ve Dış Servis için yeni bir tanım hazırlayabilirsiniz.</p>
            </div>
            <button type="button" onClick={() => startEdit(null)}>Yeni tanım hazırla</button>
          </div>
        </td></tr>}
      </tbody>
    </table></div>
    {!isPattern && !state.loading && !state.error && !rows.length && <p role="status">Uygun tanım bulunamadı.{index === 2 ? ' Bu Client ve Dış Servis için henüz bayatlama tanımı bulunmuyor.' : editable ? ' Yeni tanım hazırlayabilirsiniz.' : ' Yeni tanım seçeneğiyle kayıt hazırlayabilirsiniz.'}</p>}
    {index === 2 && emptyDefinitions && <button type="button" className="secondary" disabled={!!editing} onClick={() => startEdit(null)}>Yeni tanım hazırla</button>}
    {state.data && (!isPattern || state.data.totalElements > 0 || staged.length > 0) && <div className="request-pagination"><span>{state.data.totalElements} kayıt · Sayfa {state.data.number + 1} / {Math.max(1, state.data.totalPages)}{editable && ` · ${staged.length} taslak işlem`}</span>
      <button type="button" className="secondary" disabled={!!editing || !query.page} onClick={() => setQuery(value => ({ ...value, page: value.page - 1 }))}>Önceki sayfa</button>
      <button type="button" className="secondary" disabled={!!editing || query.page + 1 >= state.data.totalPages} onClick={() => setQuery(value => ({ ...value, page: value.page + 1 }))}>Sonraki sayfa</button></div>}
    {staged.length > 0 && <p className="hint">Taslak satırlar filtre ve sayfadan bağımsız olarak listenin başında gösterilir.</p>}
    {selected && <div className="wizard-selection"><strong>Seçilen tanım · {selected._draftKey ? 'Yeni' : `#${selected.id}`}</strong><Details index={index} row={selected} /></div>}
  </div>;
}

function NewDefinition({ index, value, onChange }) {
  const field = (key, label, props = {}) => <label key={key} htmlFor={`wizard-${key}`}>{label}<input id={`wizard-${key}`} value={value[key]}
    onChange={event => onChange({ ...value, [key]: event.target.value })} {...props} /></label>;
  return <div className="wizard-fields">
    {index < 2 && <>{field('code', 'Code', { required: true, maxLength: 64 })}{field('name', 'Name', { required: true, maxLength: 200 })}</>}
    {index === 1 && field('url', 'URL', { required: true, maxLength: 2048, placeholder: 'https://servis.example/query' })}
    {index === 2 && <>
      {field('cacheSeconds', 'Cache Süresi (saniye)', { required: true, type: 'number', min: 0, max: 3153600000, step: 1 })}
      {field('connectTimeout', 'Connection Timeout', { type: 'number', min: 0, max: 2147483647, step: 1 })}
      {field('socketTimeout', 'Socket Timeout', { type: 'number', min: 0, max: 2147483647, step: 1 })}
      <p className="hint">Cache süresi 0 ise cache kullanılmaz. Boş timeout alanları uygulamanın varsayılan ayarlarını kullanır. Süre değişiklikleri bu tanıma bağlı bu kullanıma bağlı cache kayıtlarının geçerliliğini de etkiler.</p>
    </>}
    {index >= 3 && <>{field('itemPath', 'Item Path', { required: true, maxLength: 2048, placeholder: index === 3 ? 'kimlikTipi + kimlikNo' : 'islemSonucu' })}
      <p className="hint">Alanları + ile birleştirin. Yeni şablonda alanların yazılış sırası kullanılır. {index === 3 ? 'Request değerleri | ile birleştirilerek cache key oluşturulur.' : 'Her değer satırı alternatif bir eşleşmedir. Birden fazla alanın değerlerini aynı sırada | ile ayırın.'}</p></>}
    {index === 4 && <div className="wizard-values"><strong>Item Path Value</strong>
      {value.itemPathValues.map((tuple, position) => <div className="wizard-value" key={position}>
        <input aria-label={`Item Path Value ${position + 1}`} value={tuple} onChange={event => onChange({ ...value, itemPathValues: value.itemPathValues.map((old, i) => i === position ? event.target.value : old) })} />
        <IconActionButton action="delete" label={`Değer ${position + 1} kaldır`} onClick={() => onChange({ ...value, itemPathValues: value.itemPathValues.filter((_, i) => i !== position) })} />
      </div>)}
      <button type="button" className="secondary" onClick={() => onChange({ ...value, itemPathValues: [...value.itemPathValues, ''] })}>Değer ekle</button>
      {!value.itemPathValues.length && <p className="hint">Değer eklemezseniz yalnızca alanların varlığı kontrol edilir.</p>}
    </div>}
  </div>;
}

export default function CacheWizardWorkspace({ api, permissions, onEditingChange }) {
  const access = operationAccess(permissions);
  const [choices, setChoices] = useState(initial);
  const [staged, setStaged] = useState(() => defaults.map(() => []));
  const [editorOpen, setEditorOpen] = useState(false);
  const [step, setStep] = useState(0);
  const [direction, setDirection] = useState('forward');
  const [dirty, setDirty] = useState(false);
  const [busy, setBusy] = useState(false);
  const [uncertain, setUncertain] = useState(false);
  const [notice, setNotice] = useState(null);
  const [result, setResult] = useState(null);
  const pending = useRef(null), inFlight = useRef(false), page = useRef(null), mounted = useRef(true);
  useEffect(() => { mounted.current = true; return () => { mounted.current = false; }; }, []);
  useEffect(() => { onEditingChange?.({ dirty, busy }); return () => onEditingChange?.({ dirty: false, busy: false }); }, [dirty, busy, onEditingChange]);
  useEffect(() => {
    if (!dirty && !busy) return;
    const warn = event => { event.preventDefault(); event.returnValue = ''; };
    window.addEventListener('beforeunload', warn); return () => window.removeEventListener('beforeunload', warn);
  }, [dirty, busy]);
  useEffect(() => {
    page.current?.focus({ preventScroll: true });
    window.scrollTo({ top: 0, left: 0, behavior: window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth' });
  }, [step]);
  if (!access.update) return <section className="panel"><h2>Wizard</h2><p role="status">Cache tanımlamak için görüntüleme ve güncelleme yetkisi gereklidir.</p></section>;

  const existingPair = savedChoice(choices[0]) && savedChoice(choices[1]);
  const hasChanges = choices.some(choice => choice.mode === 'new') || staged.some(group => group.length > 0);
  const canSelectExisting = step < 2 || (existingPair && (step === 2 || savedChoice(choices[2])));
  const change = (index, value, draftChanges = staged) => {
    if (inFlight.current || uncertain || result) return false;
    const next = choices.map((choice, i) => i === index ? value : choice);
    const nextChanges = draftChanges.map(group => [...group]);
    const changedParent = choiceKey(choices[index]) !== choiceKey(value);
    if (changedParent && index < 3) {
      const dependentStart = index < 2 ? 2 : 3;
      const hasDependentDraft = nextChanges.slice(dependentStart).some(group => group.length)
        || choices.slice(dependentStart).some(choice => choice.mode === 'new' && Object.values(choice.create).some(field => Array.isArray(field) ? field.length : String(field ?? '').trim()));
      if (hasDependentDraft
          && !window.confirm('Bu seçim değişirse bağlı adımlardaki taslak işlemler iptal edilecek. Devam etmek istiyor musunuz?')) return false;
      const pair = savedChoice(next[0]) && savedChoice(next[1]);
      if (index < 2) next[2] = empty(2, pair ? 'existing' : 'new');
      const mode = pair && savedChoice(next[2]) ? 'existing' : 'new';
      next[3] = empty(3, mode); next[4] = empty(4, mode);
      for (let i = dependentStart; i < 5; i++) nextChanges[i] = [];
    }
    setChoices(next); setStaged(nextChanges); setDirty(true); setNotice(null); pending.current = null;
    return true;
  };
  const stage = (index, entries) => {
    const next = staged.map(group => [...group]);
    let selected = choices[index].selected;
    for (const entry of entries) {
      next[index] = next[index].filter(item => item.key !== entry.key);
      const unchanged = entry.original && JSON.stringify(clean(index, entry.original)) === JSON.stringify(clean(index, entry.value));
      if (!unchanged) next[index].push(entry);
      if ((selected && rowKey(selected) === entry.key) || (index >= 2 && !entry.original && !selected)) selected = unchanged ? entry.original : draftRow(entry);
    }
    if (next[index].length > 100) { setNotice({ type: 'error', message: 'Bir adımda en fazla 100 taslak işlem hazırlayabilirsiniz.' }); return false; }
    return change(index, { ...choices[index], selected }, next);
  };
  const undo = (index, key) => {
    const entry = staged[index].find(item => item.key === key);
    if (!entry || (index >= 3 && !entry.original)) return false;
    const next = staged.map((group, i) => i === index ? group.filter(item => item.key !== key) : group);
    const selected = choices[index].selected;
    return change(index, { ...choices[index], selected: selected && rowKey(selected) === key ? entry.original : selected }, next);
  };
  const editingChanged = open => { setEditorOpen(open); if (open) setDirty(true); };
  const go = target => { setDirection(target < step ? 'backward' : 'forward'); setStep(target); setNotice(null); };
  const advance = () => {
    if (editorOpen) return;
    const error = validation(step, choices[step]);
    if (error) { setNotice({ type: 'error', message: error }); return; }
    go(step + 1);
  };
  const complete = value => {
    verifySubmission(value);
    if (value.operationId !== pending.current?.operationId) throw Object.assign(new Error('Talep sonucu doğrulanamadı.'), { uncertain: true });
    setResult(value); setDirty(false); setUncertain(false);
    setNotice({ type: ['PENDING_APPROVAL','APPROVED'].includes(value.status) ? 'success' : 'info',
      message: value.status === 'PENDING_APPROVAL' ? `Wizard talebi onaya gönderildi. Talep No: ${value.requestId}. Tanımlar henüz değiştirilmedi.`
        : `Talep durumu: ${value.status}. Ayrıntılar için Onaylar ekranını açın.` });
  };
  async function save() {
    if (inFlight.current || result || step !== 5 || editorOpen || !hasChanges) return;
    const invalid = choices.findIndex((choice, index) => validation(index, choice));
    if (invalid >= 0) { go(invalid); setNotice({ type: 'error', message: validation(invalid, choices[invalid]) }); return; }
    pending.current ??= payload(choices, crypto.randomUUID(), staged);
    inFlight.current = true; setBusy(true); setNotice(null);
    try { const value = await api('/cache-wizard', 'POST', pending.current); if (mounted.current) complete(value); }
    catch (error) { if (mounted.current) { setUncertain(!!error.uncertain); setNotice({ type: 'error', message: error.message + (error.uncertain ? ' Sonucu kontrol edin veya aynı işlemi güvenle tekrar gönderin. Tanımlar iki kez oluşturulmaz.' : ' Talep oluşturulamadı. Taslağınız korunuyor.') }); } }
    finally { inFlight.current = false; if (mounted.current) setBusy(false); }
  }
  async function checkResult() {
    if (inFlight.current || !pending.current) return;
    inFlight.current = true; setBusy(true);
    try { const value = await api(`/cache-wizard/${pending.current.operationId}`); if (mounted.current) complete(value); }
    catch (error) { if (mounted.current) setNotice({ type: 'error', message: error.status === 404 ? 'Henüz tamamlanmış kayıt bulunamadı. İşlem sürüyor olabilir. Sonucu tekrar kontrol edebilir veya aynı işlemi tekrar gönderebilirsiniz.' : error.message }); }
    finally { inFlight.current = false; if (mounted.current) setBusy(false); }
  }
  return <section className="panel wizard-workspace" aria-labelledby="wizard-title" aria-busy={busy}>
    <h2 id="wizard-title">Wizard</h2>
    <p className="hint">Tanımları sırayla seçin veya hazırlayın. Son adımda onaya gönderilir; farklı bir yetkili onayladığında uygulanır.</p>
    {notice && <Notice {...notice} onDismiss={uncertain ? undefined : () => setNotice(null)} />}
    <div className="wizard-step-scroll"><nav className="flow-steps" aria-label="Cache tanımlama adımları" style={{ '--step-count': 6 }}><ol>
      {steps.map((label, index) => <li key={label} data-state={index === step ? 'current' : index < step ? 'complete' : 'upcoming'}>
        <button type="button" disabled={busy || uncertain || !!result || editorOpen || index > step} aria-current={step === index ? 'step' : undefined} onClick={() => go(index)}>
          <span className="step-marker" aria-hidden="true">{index < step ? '✓' : index + 1}</span><strong>{label}</strong>
        </button></li>)}
    </ol></nav></div>
    <form onSubmit={event => { event.preventDefault(); if (step === 5) { if (!uncertain) void save(); } else advance(); }}>
      <fieldset disabled={busy || uncertain || !!result} className="wizard-fieldset">
        <div key={step} className="flow-page" data-direction={direction} ref={page} tabIndex={-1} role="region" aria-label={steps[step]}>
          <h3>{steps[step]}</h3>
          {step < 5 ? <>
            {step >= 2 && <p className="wizard-context">{(choices[0].selected ?? choices[0].create).code} → {(choices[1].selected ?? choices[1].create).code}</p>}
            {step < 2 && <div className="wizard-mode" role="group" aria-label="Tanım seçimi">
              <label><input type="radio" name="wizard-mode" checked={choices[step].mode === 'existing'} disabled={!canSelectExisting || editorOpen} onChange={() => change(step, { ...choices[step], mode: 'existing' })} />Mevcut tanımı seç</label>
              <label><input type="radio" name="wizard-mode" disabled={editorOpen} checked={choices[step].mode === 'new'} onChange={() => change(step, { ...choices[step], mode: 'new', selected: null })} />Yeni tanım</label>
            </div>}
            {!canSelectExisting && <p className="hint">Önceki adımda yeni bir tanım hazırlandığı için bu ilişki için de yeni tanım hazırlanacak.</p>}
            {choices[step].mode === 'existing'
              ? <ExistingPicker key={step} api={api} index={step} clientId={step >= 2 ? choices[0].selected?.id : undefined} serviceId={step >= 2 ? choices[1].selected?.id : undefined}
                selected={choices[step].selected} onSelect={row => change(step, { ...choices[step], selected: row })}
                staged={staged[step]} onStage={entries => stage(step, entries)} onUndo={key => undo(step, key)}
                onEditorChange={editingChanged} onError={message => setNotice({ type: 'error', message })} />
              : <NewDefinition index={step} value={choices[step].create} onChange={value => change(step, { ...choices[step], create: value })} />}
          </> : <>
            {!hasChanges && !result && <Notice type="info" message={noChangesMessage} />}
            {hasChanges && <p className="hint">Seçili tanımları ve aşağıdaki taslak işlemleri kontrol edin. Onaya gönder ile tüm ekleme ve güncelleme işlemleri tek talepte toplanır; checker onayında birlikte uygulanır.</p>}
            <div className="wizard-review">{choices.map((choice, index) => <article key={keys[index]}>
              <div className="wizard-review-heading"><h4>{steps[index]}</h4><span className={`wizard-badge ${choice.mode === 'new' ? 'wizard-badge-new' : ''}`}>{choice.mode === 'new' || choice.selected?._draftKey ? 'Yeni' : staged[index].some(item => item.key === rowKey(choice.selected)) ? `Güncellenecek · #${choice.selected.id}` : `Mevcut · #${choice.selected.id}`}</span>
                <button type="button" className="secondary" aria-label={`${steps[index]} adımına dön`} onClick={() => go(index)}>Gözden geçir</button></div>
              <Details index={index} row={choice.mode === 'existing' ? choice.selected : choice.create} />
            </article>)}</div>
            {staged.some(group => group.length) && <section className="wizard-change-review" aria-label="Bekleyen değişiklikler">
              <h3>Bekleyen değişiklikler</h3>
              {staged.flatMap((group, index) => group.map(item => <article key={`${index}:${item.key}`} className="wizard-change-update">
                <h4>{steps[index]} · {actionLabel(item)} · {rowLabel(draftRow(item))}</h4>
                {item.original && <div><strong>Mevcut değerler</strong><Details index={index} row={item.original} /></div>}
                <div><strong>{item.original ? 'Yeni değerler' : 'Eklenecek değerler'}</strong><Details index={index} row={item.value} /></div>
                <button type="button" className="secondary" aria-label={`${steps[index]} işlemlerini gözden geçir`} onClick={() => go(index)}>Gözden geçir</button>
              </article>))}
            </section>}
          </>}
        </div>
        {!result && <div className="wizard-footer"><span>Adım {step + 1} / 6</span>
          {step > 0 && <button type="button" className="secondary" disabled={editorOpen} onClick={() => go(step - 1)}>Geri</button>}
          <button type="submit" disabled={editorOpen || (step === 5 && !hasChanges)}>{step < 5 ? 'Devam et' : busy ? 'Gönderiliyor…' : 'Onaya gönder'}</button>
        </div>}
      </fieldset>
    </form>
    {uncertain && <div className="wizard-footer"><button className="secondary" disabled={busy} onClick={checkResult}>Talep sonucunu kontrol et</button>
      <button disabled={busy} onClick={save}>Aynı işlemi tekrar gönder</button></div>}
    {result && <div className="wizard-footer"><button onClick={() => { setChoices(initial()); setStaged(defaults.map(() => [])); setEditorOpen(false); setStep(0); setResult(null); setNotice(null); pending.current = null; }}>Yeni cache tanımı</button></div>}
  </section>;
}
