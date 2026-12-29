import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import CacheWizardWorkspace from './CacheWizardWorkspace.jsx';

const client = { id: 1, version: 2, code: 'ERP', name: 'ERP Sistemi' };
const service = { id: 2, version: 3, code: 'GIB', name: 'Vergi', url: 'http://localhost:9090/gib/query' };
const usage = { id: 3, version: 1, cacheSeconds: 3600, connectTimeout: 3000, socketTimeout: 5000 };
const request = { id: 4, version: 2, itemPath: 'kimlikTipi + kimlikNo' };
const response = { id: 5, version: 4, itemPath: 'result', itemPathValues: ['OK','SUCCESS'] };
const records = { '/clients': client, '/external-services': service, '/service-usages': usage, '/request-patterns': request, '/response-patterns': response };
const resultFor = body => ({ operationId: body.operationId, requestId: body.operationId, status: 'PENDING_APPROVAL', operationType: 'CACHE_WIZARD' });
function setup({ update = true, mutate, read, onEditingChange } = {}) {
  const api = vi.fn(async (path, method = 'GET', body) => {
    if (method !== 'GET') return mutate ? mutate(path, method, body) : resultFor(body);
    if (read) { const result = await read(path); if (result !== undefined) return result; }
    const row = records[path.split('?')[0]];
    return { content: row ? [row] : [], number: 0, totalPages: 1, totalElements: row ? 1 : 0 };
  });
  const view = render(<CacheWizardWorkspace api={api} permissions={{ operations: { read: true, update } }} onEditingChange={onEditingChange} />);
  return { api, ...view };
}
const change = (label, value) => fireEvent.change(screen.getByLabelText(label), { target: { value } });
const next = () => fireEvent.click(screen.getByRole('button', { name: 'Devam et' }));
function expectUnchangedReview(api) {
  expect(screen.getByRole('status')).toHaveTextContent('Oluşturmak istediğiniz tanım zaten mevcuttur, değişiklik yaparak tekrar deneyiniz');
  const save = screen.getByRole('button', { name: 'Onaya gönder' });
  expect(save).toBeDisabled();
  fireEvent.click(save);
  fireEvent.submit(save.closest('form'));
  expect(api.mock.calls.every(([, method]) => !method || method === 'GET')).toBe(true);
}
const chooseNew = () => fireEvent.click(screen.getByRole('radio', { name: 'Yeni tanım' }));
async function chooseExisting() {
  fireEvent.click(await screen.findByRole('radio', { name: /^Seç:/ }));
  next();
}
async function existingToReview() { for (let i = 0; i < 5; i++) await chooseExisting(); }
const accept = () => fireEvent.click(screen.getByRole('button', { name: 'Tamam' }));
async function openNewPattern() {
  fireEvent.click(await screen.findByRole('button', { name: 'Yeni tanım hazırla' }));
}
async function editPattern() { fireEvent.click(await screen.findByRole('button', { name: /^Düzenle:/ })); }
async function newToReview() {
  await chooseExisting(); await chooseExisting(); await chooseExisting();
  await openNewPattern(); change('Item Path','kimlikTipi + kimlikNo'); accept(); next();
  await openNewPattern(); change('Item Path','result + active'); fireEvent.click(screen.getByRole('button', { name: 'Değer ekle' }));
  change('Item Path Value 1','OK|true'); fireEvent.click(screen.getByRole('button', { name: 'Değer ekle' }));
  change('Item Path Value 2','SUCCESS|true'); accept(); next();
}
async function editedToReview() {
  await chooseExisting(); await chooseExisting(); await chooseExisting();
  await editPattern(); change('Item Path','kimlikNo'); accept(); await chooseExisting();
  await editPattern(); change('Item Path','result + active');
  change('Item Path Value 1','OK|true'); change('Item Path Value 2','SUCCESS|true'); accept(); await chooseExisting();
}
afterEach(() => vi.restoreAllMocks());
describe('Wizard', () => {
  it('keeps client and service tables selection-only while offering new definition mode', async () => {
    const { api } = setup();
    for (let i = 0; i < 5; i++) {
      await screen.findByRole('radio', { name: /^Seç:/ });
      expect(screen.queryByRole('checkbox')).not.toBeInTheDocument();
      expect(screen.queryByRole('button', { name: /^Kaldır:/ })).not.toBeInTheDocument();
      if (i < 2) {
        expect(screen.queryByRole('button', { name: 'Yeni kayıt' })).not.toBeInTheDocument();
        expect(screen.queryByRole('button', { name: /^Düzenle:/ })).not.toBeInTheDocument();
        expect(screen.getByRole('radio', { name: 'Yeni tanım' })).toBeEnabled();
        expect(screen.queryByRole('columnheader', { name: 'İşlemler' })).not.toBeInTheDocument();
      } else {
        if (i === 2) {
          expect(screen.queryByRole('button', { name: 'Yeni kayıt' })).not.toBeInTheDocument();
          expect(screen.queryByRole('radio', { name: 'Yeni tanım' })).not.toBeInTheDocument();
          expect(screen.queryByRole('button', { name: 'Yeni tanım hazırla' })).not.toBeInTheDocument();
        } else {
          expect(screen.queryByRole('button', { name: 'Yeni kayıt' })).not.toBeInTheDocument();
          expect(screen.queryByRole('button', { name: 'Yeni tanım hazırla' })).not.toBeInTheDocument();
        }
        expect(screen.getByRole('button', { name: /^Düzenle:/ })).toBeEnabled();
      }
      await chooseExisting();
    }
    expectUnchangedReview(api);
  });
  it.each(['/clients', '/external-services'])('offers a new definition when %s is empty', async endpoint => {
    setup({ read: path => path.startsWith(`${endpoint}?`) ? { content: [], number: 0, totalPages: 0, totalElements: 0 } : undefined });
    if (endpoint === '/external-services') await chooseExisting();
    expect(await screen.findByText(/Yeni tanım seçeneğiyle kayıt hazırlayabilirsiniz/)).toBeVisible();
    expect(screen.queryByRole('button', { name: 'Yeni kayıt' })).not.toBeInTheDocument();
    expect(screen.getByRole('radio', { name: 'Yeni tanım' })).toBeEnabled();
    next(); expect(screen.getByRole('alert')).toHaveTextContent('mevcut bir tanım seçin');
  });
  it('prepares a new client and service through mode selection and saves only at the final step', async () => {
    const { api } = setup();
    chooseNew(); change('Code','NEW_CLIENT'); change('Name','Yeni Client');
    fireEvent.click(screen.getByRole('radio', { name: 'Mevcut tanımı seç' }));
    expect(await screen.findByRole('radio', { name: 'Seç: ERP (#1)' })).toBeEnabled();
    expect(screen.queryByRole('button', { name: 'Yeni kayıt' })).not.toBeInTheDocument();
    chooseNew(); expect(screen.getByLabelText('Code')).toHaveValue('NEW_CLIENT'); next();
    chooseNew(); change('Code','NEW_SERVICE'); change('Name','Yeni Servis'); change('URL','https://example.test/query'); next();
    expect(screen.queryByRole('radio', { name: 'Yeni tanım' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Yeni kayıt' })).not.toBeInTheDocument();
    change('Cache Süresi (saniye)','60'); next(); change('Item Path','id'); next(); change('Item Path','result'); next();
    expect(api.mock.calls.every(([,method]) => !method || method === 'GET')).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Onaya gönder' })); await screen.findByText(/Wizard talebi onaya gönderildi/);
    const writes = api.mock.calls.filter(([,method]) => method === 'POST');
    expect(writes).toHaveLength(1);
    expect(writes[0][2]).toMatchObject({
      client: { create: { code: 'NEW_CLIENT', name: 'Yeni Client' } },
      externalService: { create: { code: 'NEW_SERVICE', name: 'Yeni Servis', url: 'https://example.test/query' } },
    });
  });
  it('creates a staleness definition only when the selected pair has none and saves it at the final step', async () => {
    const { api } = setup({ read: path => path.startsWith('/service-usages?') ? { content: [], number: 0, totalPages: 0, totalElements: 0 } : undefined });
    await chooseExisting(); await chooseExisting();
    fireEvent.click(await screen.findByRole('button', { name: 'Yeni tanım hazırla' }));
    expect(screen.queryByRole('button', { name: 'Yeni kayıt' })).not.toBeInTheDocument();
    expect(screen.queryByRole('radio', { name: 'Yeni tanım' })).not.toBeInTheDocument();
    change('Cache Süresi (saniye)','60'); fireEvent.click(screen.getByRole('button', { name: 'Tamam' }));
    expect(screen.queryByRole('button', { name: 'Yeni tanım hazırla' })).not.toBeInTheDocument();
    expect(screen.getByRole('radio', { name: /^Seç: Bayatlama/ })).toBeChecked();
    next(); change('Item Path','id'); next(); change('Item Path','result'); next();
    expect(api.mock.calls.every(([,method]) => !method || method === 'GET')).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Onaya gönder' })); await screen.findByText(/Wizard talebi onaya gönderildi/);
    const body = api.mock.calls.find(([,method]) => method === 'POST')[2];
    expect(body.usage).toEqual({ draftKey: body.changes.usages[0].draftKey });
    expect(body.changes.usages).toHaveLength(1);
    expect(body.changes.usages[0].value).toEqual({ cacheSeconds: 60, connectTimeout: null, socketTimeout: null });
  });
  it('does not enable staleness creation when listing fails', async () => {
    setup({ read: path => { if (path.startsWith('/service-usages?')) throw new Error('Liste yüklenemedi'); } });
    await chooseExisting(); await chooseExisting();
    expect(await screen.findByRole('alert')).toHaveTextContent('Liste yüklenemedi');
    expect(screen.queryByRole('button', { name: 'Yeni tanım hazırla' })).not.toBeInTheDocument();
    expect(screen.queryByRole('radio', { name: 'Yeni tanım' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Yeni kayıt' })).not.toBeInTheDocument();
  });
  it.each([3,4])('creates a pattern from an empty list at step %s without early writes', async index => {
    const endpoint = index === 3 ? '/request-patterns?' : '/response-patterns?';
    const { api } = setup({ read: path => path.startsWith(endpoint) ? { content: [], number: 0, totalPages: 0, totalElements: 0 } : undefined });
    for (let i = 0; i < index; i++) await chooseExisting();
    expect(screen.queryByRole('radio', { name: 'Yeni tanım' })).not.toBeInTheDocument();
    const create = await screen.findByRole('button', { name: 'Yeni tanım hazırla' });
    const table = screen.getByRole('table');
    expect(within(table).getByRole('status')).toHaveTextContent('Uygun tanım bulunamadı.');
    expect(table).toHaveAttribute('data-empty', 'true');
    expect(table).toContainElement(create);
    expect(create.closest('td')).toHaveAttribute('colspan', index === 3 ? '3' : '4');
    expect(within(table).queryByRole('button', { name: 'Yeni kayıt' })).not.toBeInTheDocument();
    fireEvent.click(create);
    expect(screen.queryByText('Uygun tanım bulunamadı.')).not.toBeInTheDocument();
    change('Item Path','newField'); accept(); next();
    if (index === 3) await chooseExisting();
    expect(api.mock.calls.every(([,method]) => !method || method === 'GET')).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Onaya gönder' })); await screen.findByText(/Wizard talebi onaya gönderildi/);
    const body = api.mock.calls.find(([,method]) => method === 'POST')[2];
    expect(body.changes[index === 3 ? 'requestPatterns' : 'responsePatterns'][0].value.itemPath).toBe('newField');
  });
  it('stages updates to both templates without removal and submits their original references', async () => {
    const { api } = setup();
    await editedToReview();
    const review = within(screen.getByRole('region', { name: 'Bekleyen değişiklikler' }));
    expect(review.getAllByRole('heading', { name: /Güncellenecek/ })).toHaveLength(2);
    expect(screen.queryByText(/Kaldırılacak/)).not.toBeInTheDocument();
    expect(api.mock.calls.every(([,method]) => !method || method === 'GET')).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Onaya gönder' }));
    await screen.findByText(/Wizard talebi onaya gönderildi/);
    const body = api.mock.calls.find(([,method]) => method === 'POST')[2];
    expect(body.requestPattern).toEqual({ existing: { id: 4, version: 2 } });
    expect(body.responsePattern).toEqual({ existing: { id: 5, version: 4 } });
    expect(body.changes.requestPatterns).toEqual([{ existing: { id: 4, version: 2 }, value: { itemPath: 'kimlikNo' } }]);
    expect(body.changes.responsePatterns[0].value.itemPathValues).toEqual(['OK|true', 'SUCCESS|true']);
    expect(body.changes).not.toHaveProperty('requestPatternDeletions');
    expect(body.changes).not.toHaveProperty('responsePatternDeletions');
    expect(api.mock.calls.filter(([,method]) => method === 'POST')).toHaveLength(1);
  });
  it.each([3,4])('requires a selected template at step %s, even after editing an unselected row', async index => {
    const { api } = setup(); for (let i = 0; i < index; i++) await chooseExisting();
    await screen.findByRole('radio', { name: /^Seç:/ });
    next(); expect(screen.getByRole('alert')).toHaveTextContent('en az bir şablon seçin');
    expect(screen.queryByRole('button', { name: /^Kaldır:/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Yeni tanım hazırla' })).not.toBeInTheDocument();
    await editPattern(); change('Item Path', 'updatedField'); accept();
    expect(screen.getByRole('radio', { name: /^Seç:/ })).not.toBeChecked();
    next(); expect(screen.getByRole('alert')).toHaveTextContent('en az bir şablon seçin');
    await chooseExisting();
    expect(screen.queryByRole('region', { name: index === 3 ? 'İstek Şablonu' : 'Yanıt Şablonu' })).not.toBeInTheDocument();
    expect(api.mock.calls.every(([,method]) => !method || method === 'GET')).toBe(true);
  });
  it.each([3,4])('keeps a new template selected and editable at step %s without offering removal or a second draft', async index => {
    const endpoint = index === 3 ? '/request-patterns?' : '/response-patterns?';
    const { api } = setup({ read: path => path.startsWith(endpoint) ? { content: [], number: 0, totalPages: 0, totalElements: 0 } : undefined });
    for (let i = 0; i < index; i++) await chooseExisting();
    await openNewPattern(); change('Item Path','temporary'); accept();
    expect(screen.getByRole('radio', { name: 'Seç: temporary (Yeni)' })).toBeChecked();
    expect(screen.queryByRole('button', { name: 'Yeni tanım hazırla' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^Kaldır:/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^İşlemi geri al:/ })).not.toBeInTheDocument();
    await editPattern(); change('Item Path','finalField'); accept();
    fireEvent.click(screen.getByRole('button', { name: 'Listeyi yenile' }));
    await waitFor(() => expect(screen.getByRole('button', { name: 'Listeyi yenile' })).toBeEnabled());
    expect(screen.getByRole('radio', { name: 'Seç: finalField (Yeni)' })).toBeChecked();
    next(); if (index === 3) await chooseExisting();
    fireEvent.click(screen.getByRole('button', { name: 'Onaya gönder' }));
    await screen.findByText(/Wizard talebi onaya gönderildi/);
    const body = api.mock.calls.find(([,method]) => method === 'POST')[2];
    const key = index === 3 ? 'requestPatterns' : 'responsePatterns';
    expect(body.changes[key]).toHaveLength(1);
    expect(body.changes[key][0].value.itemPath).toBe('finalField');
    expect(body[index === 3 ? 'requestPattern' : 'responsePattern'].draftKey).toBe(body.changes[key][0].draftKey);
  });
  it.each([3,4])('does not mistake an empty page for an empty full template list at step %s', async index => {
    const endpoint = index === 3 ? '/request-patterns?' : '/response-patterns?';
    setup({ read: path => path.startsWith(endpoint) ? { content: [], number: 1, totalPages: 2, totalElements: 25 } : undefined });
    for (let i = 0; i < index; i++) await chooseExisting();
    await waitFor(() => expect(screen.queryByText('Tanımlar yükleniyor…')).not.toBeInTheDocument());
    expect(screen.queryByRole('button', { name: 'Yeni tanım hazırla' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^Kaldır:/ })).not.toBeInTheDocument();
    next(); expect(screen.getByRole('alert')).toHaveTextContent('en az bir şablon seçin');
  });
  it('does not stage unchanged templates and can undo an update without removing its selected row', async () => {
    const { api } = setup(); for (let i = 0; i < 4; i++) await chooseExisting();
    fireEvent.click(await screen.findByRole('radio', { name: /^Seç:/ }));
    await editPattern(); accept();
    expect(screen.queryByRole('button', { name: 'İşlemi geri al: result' })).not.toBeInTheDocument();
    await editPattern(); change('Item Path Value 1','NEW'); accept();
    fireEvent.click(screen.getByRole('button', { name: 'İşlemi geri al: result' }));
    expect(screen.getByRole('radio', { name: 'Seç: result (#5)' })).toBeChecked();
    expect(screen.queryByRole('button', { name: 'İşlemi geri al: result' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^Kaldır:/ })).not.toBeInTheDocument();
    next(); expectUnchangedReview(api);
  });
  it('stages related edits and additions until the final save, without client or service mutations', async () => {
    const { api } = setup(); await chooseExisting(); await chooseExisting();
    fireEvent.click(await screen.findByRole('radio', { name: /^Seç: Bayatlama/ }));
    fireEvent.click(screen.getByRole('button', { name: 'Düzenle: Bayatlama #3' })); change('Cache Süresi (saniye)','7200');
    expect(screen.getByRole('button', { name: 'Devam et' })).toBeDisabled();
    fireEvent.click(screen.getByRole('button', { name: 'Tamam' })); next();
    await screen.findByRole('radio', { name: /^Seç:/ });
    await editPattern(); change('Item Path','newId'); fireEvent.click(screen.getByRole('button', { name: 'Tamam' }));
    fireEvent.click(screen.getByRole('radio', { name: 'Seç: newId (#4)' })); next();
    await screen.findByRole('radio', { name: /^Seç:/ });
    fireEvent.click(screen.getByRole('button', { name: 'Düzenle: result' })); change('Item Path Value 1','NEW'); fireEvent.click(screen.getByRole('button', { name: 'Tamam' }));
    fireEvent.click(screen.getByRole('button', { name: 'Listeyi yenile' }));
    await waitFor(() => expect(api.mock.calls.filter(([path]) => path.startsWith('/response-patterns?'))).toHaveLength(2));
    fireEvent.click(screen.getByRole('button', { name: 'Düzenle: result' })); change('Item Path Value 1','DISCARD'); fireEvent.click(screen.getByRole('button', { name: 'Vazgeç' }));
    await chooseExisting();
    expect(api.mock.calls.every(([,method]) => !method || method === 'GET')).toBe(true);
    expect(within(screen.getByRole('region', { name: 'Bekleyen değişiklikler' })).getAllByText('Mevcut değerler')).toHaveLength(3);
    fireEvent.click(screen.getByRole('button', { name: 'Onaya gönder' })); await screen.findByText(/Wizard talebi onaya gönderildi/);
    const body = api.mock.calls.find(([,method]) => method === 'POST')[2];
    expect(body.changes.clients).toEqual([]); expect(body.changes.externalServices).toEqual([]);
    expect(body.changes.usages[0].value.cacheSeconds).toBe(7200);
    expect(body.requestPattern).toEqual({ existing: { id: 4, version: 2 } });
    expect(body.changes.responsePatterns[0]).toEqual({ existing: { id: 5, version: 4 }, value: { itemPath: 'result', itemPathValues: ['NEW','SUCCESS'] } });
  });
  it('keeps two new templates local until one final save and starts a clean wizard after success', async () => {
    const onEditingChange = vi.fn(), { api } = setup({ onEditingChange, read: path => /\/(request|response)-patterns\?/.test(path) ? { content: [], number: 0, totalPages: 0, totalElements: 0 } : undefined });
    await newToReview();
    expect(screen.getByRole('region', { name: 'Özet ve Onaya Gönder' })).toHaveTextContent('ERP');
    expect(screen.getByRole('region', { name: 'Özet ve Onaya Gönder' })).toHaveTextContent('OK|true');
    expect(screen.getAllByText('Yeni', { exact: true })).toHaveLength(2);
    expect(api.mock.calls.every(([, method]) => !method || method === 'GET')).toBe(true);
    expect(onEditingChange).toHaveBeenLastCalledWith({ dirty: true, busy: false });
    fireEvent.click(screen.getByRole('button', { name: 'Onaya gönder' }));
    await screen.findByText(/Wizard talebi onaya gönderildi/);
    const writes = api.mock.calls.filter(([,method]) => method === 'POST');
    expect(writes).toHaveLength(1);
    expect(writes[0]).toEqual(['/cache-wizard','POST',expect.objectContaining({
      operationId: expect.any(String), client: { existing: { id: 1, version: 2 } },
      externalService: { existing: { id: 2, version: 3 } },
      usage: { existing: { id: 3, version: 1 } },
      requestPattern: { draftKey: expect.any(String) },
      responsePattern: { draftKey: expect.any(String) },
      changes: expect.objectContaining({
        requestPatterns: [{ draftKey: expect.any(String), value: { itemPath: 'kimlikTipi + kimlikNo' } }],
        responsePatterns: [{ draftKey: expect.any(String), value: { itemPath: 'result + active', itemPathValues: ['OK|true','SUCCESS|true'] } }],
      }),
    })]);
    expect(onEditingChange).toHaveBeenLastCalledWith({ dirty: false, busy: false });
    fireEvent.click(screen.getByRole('button', { name: 'Yeni cache tanımı' }));
    expect(screen.getByRole('region', { name: 'Client' })).toBeVisible();
    expect(screen.queryByRole('button', { name: 'Onaya gönder' })).not.toBeInTheDocument();
  });
  it('blocks unchanged selections, then allows saving after revisiting and editing a definition', async () => {
    const { api } = setup(); await existingToReview();
    expect(api).toHaveBeenCalledWith('/service-usages?page=0&clientId=1&externalServiceId=2');
    expect(api).toHaveBeenCalledWith('/request-patterns?page=0&clientId=1&externalServiceId=2');
    expect(api).toHaveBeenCalledWith('/response-patterns?page=0&clientId=1&externalServiceId=2');
    expectUnchangedReview(api);
    fireEvent.click(screen.getByRole('button', { name: 'Bayatlama adımına dön' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Düzenle: Bayatlama #3' }));
    change('Cache Süresi (saniye)', '7200'); accept(); next();
    await chooseExisting(); await chooseExisting();
    expect(screen.queryByText(/Oluşturmak istediğiniz tanım zaten mevcuttur/)).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Onaya gönder' })).toBeEnabled();
    fireEvent.click(screen.getByRole('button', { name: 'Onaya gönder' })); await screen.findByText(/Wizard talebi onaya gönderildi/);
    expect(api).toHaveBeenCalledWith('/cache-wizard','POST',expect.objectContaining({
      client: { existing: { id: 1, version: 2 } }, externalService: { existing: { id: 2, version: 3 } },
      usage: { existing: { id: 3, version: 1 } }, requestPattern: { existing: { id: 4, version: 2 } }, responsePattern: { existing: { id: 5, version: 4 } },
    }));
  });
  it('supports a new response with otherwise existing definitions', async () => {
    const { api } = setup({ read: path => path.startsWith('/response-patterns?') ? { content: [], number: 0, totalPages: 0, totalElements: 0 } : undefined }); for (let i = 0; i < 4; i++) await chooseExisting();
    await openNewPattern(); change('Item Path','islemSonucu'); accept(); next();
    fireEvent.click(screen.getByRole('button', { name: 'Onaya gönder' })); await screen.findByText(/Wizard talebi onaya gönderildi/);
    expect(api.mock.calls.find(([,m]) => m === 'POST')[2].changes.responsePatterns[0].value).toEqual({ itemPath: 'islemSonucu', itemPathValues: [] });
  });
  it('requires confirmation before changing the selected client with pending related edits', async () => {
    const other = { ...client, id: 9, code: 'CRM' };
    const { api } = setup({ read: path => path.startsWith('/clients?') ? { content: [client, other], number: 0, totalPages: 1, totalElements: 2 } : undefined });
    fireEvent.click(await screen.findByRole('radio', { name: 'Seç: ERP (#1)' })); next();
    for (let i = 1; i < 4; i++) await chooseExisting();
    await screen.findByRole('radio', { name: /^Seç:/ });
    fireEvent.click(screen.getByRole('button', { name: 'Düzenle: result' })); change('Item Path Value 1','NEW'); fireEvent.click(screen.getByRole('button', { name: 'Tamam' }));
    await chooseExisting(); fireEvent.click(screen.getByRole('button', { name: 'Client adımına dön' }));
    const confirm = vi.spyOn(window,'confirm').mockReturnValue(false);
    fireEvent.click(await screen.findByRole('radio', { name: 'Seç: CRM (#9)' }));
    expect(confirm).toHaveBeenCalledOnce(); expect(screen.getByRole('radio', { name: 'Seç: ERP (#1)' })).toBeChecked();
    confirm.mockReturnValue(true); fireEvent.click(screen.getByRole('radio', { name: 'Seç: CRM (#9)' })); next(); next();
    expect(await screen.findByRole('radio', { name: /^Seç:/ })).not.toBeChecked();
    for (let i = 2; i < 5; i++) await chooseExisting();
    expect(screen.queryByRole('region', { name: 'Bekleyen değişiklikler' })).not.toBeInTheDocument();
    expect(api.mock.calls.every(([,method]) => !method || method === 'GET')).toBe(true);
  });
  it('requires selection and validates response tuple arity before reaching review', async () => {
    setup(); next(); expect(await screen.findByRole('alert')).toHaveTextContent('mevcut bir tanım seçin');
    for (let i = 0; i < 4; i++) await chooseExisting();
    await editPattern(); change('Item Path','result + status'); change('Item Path Value 1','OK'); accept();
    expect(screen.getByRole('alert')).toHaveTextContent('değer sayısı');
    expect(screen.queryByRole('button', { name: 'Onaya gönder' })).not.toBeInTheDocument();
    change('Item Path Value 1','OK|ACTIVE'); change('Item Path Value 2','SUCCESS|ACTIVE'); accept(); await chooseExisting(); expect(screen.getByRole('button', { name: 'Onaya gönder' })).toBeVisible();
  });
  it('keeps drafts on a known conflict and permits returning to the affected step', async () => {
    const { api } = setup({ mutate: async () => { throw Object.assign(new Error('Client tanımı değişti.'), { status: 409 }); } });
    await editedToReview(); fireEvent.click(screen.getByRole('button', { name: 'Onaya gönder' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Taslağınız korunuyor');
    fireEvent.click(screen.getByRole('button', { name: 'Client adımına dön' }));
    expect(await screen.findByRole('radio', { name: 'Seç: ERP (#1)' })).toBeChecked();
    expect(api.mock.calls.filter(([,m]) => m === 'POST')).toHaveLength(1);
  });
  it('checks an uncertain save without replaying a write, keeping the draft frozen until confirmed', async () => {
    let body;
    const { api } = setup({ mutate: async (_,__,sent) => { body = sent; throw Object.assign(new Error('Bağlantı kesildi'), { uncertain: true }); },
      read: path => path.startsWith('/cache-wizard/') ? resultFor(body) : undefined });
    await editedToReview(); fireEvent.click(screen.getByRole('button', { name: 'Onaya gönder' }));
    await screen.findByRole('button', { name: 'Talep sonucunu kontrol et' });
    expect(screen.getByRole('button', { name: 'Client adımına dön' })).toBeDisabled();
    fireEvent.click(screen.getByRole('button', { name: 'Talep sonucunu kontrol et' }));
    await screen.findByText(/Wizard talebi onaya gönderildi/);
    expect(api.mock.calls.filter(([,m]) => m === 'POST')).toHaveLength(1);
  });
  it('retries an uncertain save only on request with the identical operation ID and body', async () => {
    let calls = 0;
    const { api } = setup({ mutate: async (_,__,body) => { if (!calls++) throw Object.assign(new Error('Bağlantı kesildi'), { uncertain: true }); return resultFor(body); } });
    await editedToReview(); fireEvent.click(screen.getByRole('button', { name: 'Onaya gönder' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Aynı işlemi tekrar gönder' }));
    await screen.findByText(/Wizard talebi onaya gönderildi/);
    const writes = api.mock.calls.filter(([,m]) => m === 'POST'); expect(writes).toHaveLength(2); expect(writes[1]).toEqual(writes[0]);
  });
  it('supports code filtering and pagination rather than truncating existing definitions', async () => {
    const { api } = setup({ read: path => path.includes('/clients?') ? { content: [client], totalElements: 26, totalPages: 2, number: path.includes('page=1') ? 1 : 0 } : undefined });
    await screen.findByRole('radio', { name: /^Seç:/ }); fireEvent.click(screen.getByRole('button', { name: 'Sonraki sayfa' }));
    await waitFor(() => expect(api).toHaveBeenCalledWith('/clients?page=1'));
    change('Code ile filtrele','ERP'); fireEvent.click(screen.getByRole('button', { name: 'Filtrele / Yenile' }));
    await waitFor(() => expect(api).toHaveBeenCalledWith('/clients?page=0&code=ERP'));
  });
  it('guards browser exit for drafts and prevents duplicate submissions while saving', async () => {
    let finish;
    const onEditingChange = vi.fn(), { api } = setup({ onEditingChange, mutate: (_,__,body) => new Promise(resolve => { finish = () => resolve(resultFor(body)); }) });
    await editedToReview(); const event = new Event('beforeunload', { cancelable: true }); window.dispatchEvent(event); expect(event.defaultPrevented).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Onaya gönder' }));
    expect(onEditingChange).toHaveBeenLastCalledWith({ dirty: true, busy: true });
    fireEvent.submit(screen.getByRole('button', { name: 'Gönderiliyor…' }).closest('form'));
    expect(api.mock.calls.filter(([,m]) => m === 'POST')).toHaveLength(1);
    finish(); await screen.findByText(/Wizard talebi onaya gönderildi/);
  });
  it('does not start a wizard or load definitions for a reader', () => {
    const { api } = setup({ update: false }); expect(screen.getByRole('status')).toHaveTextContent('güncelleme yetkisi gereklidir');
    expect(api).not.toHaveBeenCalled(); expect(screen.queryByRole('button', { name: 'Devam et' })).not.toBeInTheDocument();
  });
});
