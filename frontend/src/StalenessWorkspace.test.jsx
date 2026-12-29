import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import StalenessWorkspace from './StalenessWorkspace.jsx';
import { discardChangesMessage } from './unsavedChanges.js';

const client = { id: 7, code: 'ERP', name: 'ERP Sistemi' };
const service = { id: 9, code: 'GIB', name: 'Vergi' };
const row = { id: 10, version: 2, client, externalService: service, cacheSeconds: 60, connectTimeout: 100, socketTimeout: 200 };
function setup(update = true, mutate = async () => ({ operationId: 'proposal', requestId: 'proposal', status: 'PENDING_APPROVAL' }), onEditingChange) {
  const api = vi.fn(async (path, method = 'GET', body) => {
    if (method !== 'GET') return mutate(path, method, body);
    if (path.endsWith('/options')) return { clients: [client], externalServices: [service] };
    return { content: [row], totalElements: 1, totalPages: 1, number: 0 };
  });
  render(<StalenessWorkspace api={api} permissions={{ operations: { read: true, update } }} onEditingChange={onEditingChange} />);
  return api;
}
afterEach(() => vi.restoreAllMocks());
describe('Bayatlama', () => {
  it('lists columns and sends both filters', async () => {
    const api = setup();
    await screen.findByRole('cell', { name: 'ERP · ERP Sistemi' });
    expect(screen.getByRole('columnheader', { name: 'Cache Süresi (saniye)' })).toBeVisible();
    expect(screen.getByRole('columnheader', { name: 'Socket Timeout' })).toBeVisible();
    fireEvent.change(screen.getByLabelText('Client'), { target: { value: '7' } });
    fireEvent.change(screen.getByLabelText('External Service'), { target: { value: '9' } });
    fireEvent.click(screen.getByRole('button', { name: 'Filtrele' }));
    await waitFor(() => expect(api).toHaveBeenCalledWith('/service-usages?page=0&clientId=7&externalServiceId=9'));
  });
  it('hides mutations from readers', async () => {
    setup(false);
    await screen.findByRole('cell', { name: 'ERP · ERP Sistemi' });
    expect(screen.queryByRole('button', { name: 'Yeni kayıt' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^Düzenle:/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^Sil:/ })).not.toBeInTheDocument();
  });
  it('creates a definition with dropdown IDs and numeric durations', async () => {
    const api = setup();
    await screen.findByRole('cell', { name: 'ERP · ERP Sistemi' });
    fireEvent.click(screen.getByRole('button', { name: 'Yeni kayıt' }));
    expect(within(screen.getByRole('row', { name: 'Yeni kayıt' })).getAllByRole('cell')).toHaveLength(6);
    const form = within(screen.getByRole('form', { name: 'Bayatlama tanımı ekle' }));
    fireEvent.change(form.getByLabelText('Client'), { target: { value: '7' } });
    fireEvent.change(form.getByLabelText('External Service'), { target: { value: '9' } });
    fireEvent.change(form.getByLabelText('Cache Süresi (saniye)'), { target: { value: '120' } });
    fireEvent.click(form.getByRole('button', { name: 'Onaya gönder' }));
    await waitFor(() => expect(api).toHaveBeenCalledWith('/service-usages', 'POST', { clientId: 7, externalServiceId: 9, cacheSeconds: 120, connectTimeout: null, socketTimeout: null }));
    expect(await screen.findByText(/Talep onaya gönderildi/)).toBeVisible();
  });
  it('edits in place and only warns while actual unsaved changes exist', async () => {
    const onEditingChange = vi.fn();
    setup(true, async () => ({ operationId: 'proposal', requestId: 'proposal', status: 'PENDING_APPROVAL' }), onEditingChange);
    await screen.findByRole('cell', { name: 'ERP · ERP Sistemi' });
    fireEvent.click(screen.getByRole('button', { name: /^Düzenle:/ }));
    const edited = within(screen.getByRole('row', { name: 'Düzenlenen kayıt' }));
    expect(edited.getByRole('button', { name: 'Onaya gönder' })).toBeDisabled();
    expect(onEditingChange).toHaveBeenLastCalledWith({ dirty: false, busy: false });
    const input = edited.getByLabelText('Cache Süresi (saniye)');
    fireEvent.change(input, { target: { value: '180' } });
    expect(onEditingChange).toHaveBeenLastCalledWith({ dirty: true, busy: false });
    const unload = new Event('beforeunload', { cancelable: true });
    window.dispatchEvent(unload);
    expect(unload.defaultPrevented).toBe(true);
    fireEvent.change(input, { target: { value: '60' } });
    expect(onEditingChange).toHaveBeenLastCalledWith({ dirty: false, busy: false });
    const cleanUnload = new Event('beforeunload', { cancelable: true });
    window.dispatchEvent(cleanUnload);
    expect(cleanUnload.defaultPrevented).toBe(false);
    fireEvent.change(input, { target: { value: '180' } });
    fireEvent.click(edited.getByRole('button', { name: 'Onaya gönder' }));
    await screen.findByText(/Talep onaya gönderildi/);
    await waitFor(() => expect(onEditingChange).toHaveBeenLastCalledWith({ dirty: false, busy: false }));
    expect(screen.queryByRole('row', { name: 'Düzenlenen kayıt' })).not.toBeInTheDocument();
  });
  it.each(['Vazgeç', 'Listeyi yenile', 'Filtrele', 'Temizle'])('confirms discarding changes before %s', async action => {
    const api = setup();
    await screen.findByRole('cell', { name: 'ERP · ERP Sistemi' });
    fireEvent.click(screen.getByRole('button', { name: /^Düzenle:/ }));
    fireEvent.change(screen.getByLabelText('Cache Süresi (saniye)'), { target: { value: '180' } });
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
    const callsBefore = api.mock.calls.length;
    fireEvent.click(screen.getByRole('button', { name: action }));
    expect(confirm).toHaveBeenCalledWith(discardChangesMessage);
    expect(screen.getByLabelText('Cache Süresi (saniye)')).toHaveValue(180);
    expect(api).toHaveBeenCalledTimes(callsBefore);
    confirm.mockReturnValue(true);
    fireEvent.click(screen.getByRole('button', { name: action }));
    expect(screen.queryByRole('row', { name: 'Düzenlenen kayıt' })).not.toBeInTheDocument();
    await screen.findByRole('cell', { name: 'ERP · ERP Sistemi' });
  });
  it('updates with version and keeps the draft on a conflict', async () => {
    const api = setup(true, async () => { throw new Error('Kayıt başka bir işlemde değişti.'); });
    await screen.findByRole('cell', { name: 'ERP · ERP Sistemi' });
    fireEvent.click(screen.getByRole('button', { name: /^Düzenle:/ }));
    fireEvent.change(screen.getByLabelText('Cache Süresi (saniye)'), { target: { value: '180' } });
    fireEvent.click(screen.getByRole('button', { name: 'Onaya gönder' }));
    await waitFor(() => expect(api).toHaveBeenCalledWith('/service-usages/10', 'PUT', expect.objectContaining({ version: 2, cacheSeconds: 180 })));
    expect(await screen.findByRole('alert')).toHaveTextContent('Kayıt başka bir işlemde değişti.');
    expect(screen.getByLabelText('Cache Süresi (saniye)')).toHaveValue(180);
  });
  it('requires confirmation before deletion and includes the version', async () => {
    const api = setup();
    await screen.findByRole('cell', { name: 'ERP · ERP Sistemi' });
    fireEvent.click(screen.getByRole('button', { name: /^Sil:/ }));
    expect(api.mock.calls.every(([,method]) => method !== 'DELETE')).toBe(true);
    const dialog = screen.getByRole('alertdialog');
    expect(dialog).toHaveTextContent('Silme talebi onaya gönderilsin mi?');
    fireEvent.click(within(dialog).getByRole('button', { name: 'Silme talebini gönder' }));
    await waitFor(() => expect(api).toHaveBeenCalledWith('/service-usages/10?version=2', 'DELETE'));
    expect(await screen.findByText(/silme talebi onaya gönderildi/)).toBeVisible();
  });
  it('shows related-record errors without reporting a submitted request or removing the row', async () => {
    const message = 'Bu bayatlama kaydına bağlı cache verileri (response_cache) ve cache tanımları (cache_definition) bulundu. İlişkili kayıtlar varken kayıt silinemez.';
    const api = setup(true, async () => { throw Object.assign(new Error(message), { status: 409, code: 'USAGE_IN_USE' }); });
    const button = await screen.findByRole('button', { name: /^Sil:/ });
    await waitFor(() => expect(button).toBeEnabled());
    fireEvent.click(button);
    fireEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Silme talebini gönder' }));
    expect(await screen.findByRole('alert')).toHaveTextContent(message);
    expect(screen.queryByText(/silme talebi onaya gönderildi/)).not.toBeInTheDocument();
    expect(screen.getByRole('cell', { name: 'ERP · ERP Sistemi' })).toBeVisible();
    expect(api.mock.calls.filter(([, method]) => method === 'DELETE')).toEqual([['/service-usages/10?version=2', 'DELETE']]);
  });
});
