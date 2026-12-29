import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import ResponsePatternWorkspace from './ResponsePatternWorkspace.jsx';
const client = { id: 7, code: 'ERP', name: 'ERP Sistemi' };
const service = { id: 9, code: 'GIB', name: 'Vergi' };
const row = { id: 10, version: 2, client, externalService: service, itemPath: 'vkn', itemPathValues: ['OK','SUCCESS'] };
function setup(update = true, mutate = async () => ({ operationId: 'proposal', requestId: 'proposal', status: 'PENDING_APPROVAL' }), onEditingChange) {
  const api = vi.fn(async (path, method = 'GET', body) => {
    if (method !== 'GET') return mutate(path, method, body);
    if (path.endsWith('/options')) return { clients: [client], externalServices: [service] };
    return { content: [row], totalElements: 1, totalPages: 1, number: 0 };
  });
  render(<ResponsePatternWorkspace api={api} permissions={{ operations: { read: true, update } }} onEditingChange={onEditingChange} />);
  return api;
}
afterEach(() => vi.restoreAllMocks());
describe('Response rules', () => {
  it('lists related codes and item path and combines optional filters', async () => {
    const api = setup();
    await screen.findByRole('cell', { name: 'ERP' });
    expect(screen.getByRole('cell', { name: 'GIB' })).toBeVisible();
    expect(screen.getByRole('cell', { name: 'vkn' })).toBeVisible();
    fireEvent.change(screen.getByLabelText('Client Code'), { target: { value: '7' } });
    fireEvent.click(screen.getByRole('button', { name: 'Filtrele' }));
    await waitFor(() => expect(api).toHaveBeenCalledWith('/response-patterns?page=0&clientId=7'));
    await screen.findByRole('cell', { name: 'ERP' });
    fireEvent.change(screen.getByLabelText('External Service Code'), { target: { value: '9' } });
    fireEvent.click(screen.getByRole('button', { name: 'Filtrele' }));
    await waitFor(() => expect(api).toHaveBeenCalledWith('/response-patterns?page=0&clientId=7&externalServiceId=9'));
  });
  it('hides mutations from readers', async () => {
    setup(false);
    await screen.findByRole('cell', { name: 'ERP' });
    expect(screen.queryByRole('button', { name: 'Yeni kayıt' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^Düzenle:/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^Sil:/ })).not.toBeInTheDocument();
  });
  it('creates a rule from a blank table row using selected IDs', async () => {
    const api = setup();
    await screen.findByRole('cell', { name: 'ERP' });
    fireEvent.click(screen.getByRole('button', { name: 'Yeni kayıt' }));
    const edit = within(screen.getByRole('row', { name: 'Yeni kayıt' }));
    fireEvent.change(edit.getByLabelText('Client Code'), { target: { value: '7' } });
    fireEvent.change(edit.getByLabelText('External Service Code'), { target: { value: '9' } });
    fireEvent.change(edit.getByLabelText('Item Path'), { target: { value: ' kimlikTipi + kimlikNo ' } });
    fireEvent.click(edit.getByRole('button', { name: 'Onaya gönder' }));
    await waitFor(() => expect(api).toHaveBeenCalledWith('/response-patterns', 'POST', { clientId: 7, externalServiceId: 9, itemPath: 'kimlikTipi + kimlikNo', itemPathValues: [] }));
    expect(await screen.findByText(/Talep onaya gönderildi/)).toBeVisible();
  });
  it('updates with version and preserves the draft on missing usage or invalid path', async () => {
    const api = setup(true, async () => { throw new Error('Önce Bayatlama oluşturun.'); });
    await screen.findByRole('cell', { name: 'ERP' });
    fireEvent.click(screen.getByRole('button', { name: /^Düzenle:/ }));
    fireEvent.change(screen.getByLabelText('Item Path'), { target: { value: 'kimlikNo' } });
    fireEvent.click(screen.getByRole('button', { name: 'Onaya gönder' }));
    await waitFor(() => expect(api).toHaveBeenCalledWith('/response-patterns/10', 'PUT', { clientId: 7, externalServiceId: 9, itemPath: 'kimlikNo', itemPathValues: ['OK','SUCCESS'], version: 2 }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Önce Bayatlama oluşturun.');
    expect(screen.getByLabelText('Item Path')).toHaveValue('kimlikNo');
  });
  it('confirms deletion and includes the version', async () => {
    const api = setup();
    await screen.findByRole('cell', { name: 'ERP' });
    fireEvent.click(screen.getByRole('button', { name: /^Sil:/ }));
    expect(api.mock.calls.every(([,method]) => method !== 'DELETE')).toBe(true);
    fireEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Silme talebini gönder' }));
    await waitFor(() => expect(api).toHaveBeenCalledWith('/response-patterns/10?version=2', 'DELETE'));
    expect(await screen.findByText(/silme talebi onaya gönderildi/)).toBeVisible();
  });
  it('keeps changed fields when discard is cancelled and clears dirty state after saving', async () => {
    const onEditingChange = vi.fn();
    setup(true, async () => ({ operationId: 'proposal', requestId: 'proposal', status: 'PENDING_APPROVAL' }), onEditingChange);
    await screen.findByRole('cell', { name: 'ERP' });
    fireEvent.click(screen.getByRole('button', { name: /^Düzenle:/ }));
    expect(screen.getByRole('button', { name: 'Onaya gönder' })).toBeDisabled();
    fireEvent.change(screen.getByLabelText('Item Path'), { target: { value: 'kimlikNo' } });
    expect(onEditingChange).toHaveBeenLastCalledWith({ dirty: true, busy: false });
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
    fireEvent.click(screen.getByRole('button', { name: 'Listeyi yenile' }));
    expect(confirm).toHaveBeenCalledOnce();
    expect(screen.getByLabelText('Item Path')).toHaveValue('kimlikNo');
    const event = new Event('beforeunload', { cancelable: true });
    window.dispatchEvent(event);
    expect(event.defaultPrevented).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Onaya gönder' }));
    await screen.findByText(/Talep onaya gönderildi/);
    await waitFor(() => expect(onEditingChange).toHaveBeenLastCalledWith({ dirty: false, busy: false }));
  });
  it('edits, adds and removes individual values, preserving whitespace and separators', async () => {
    const api = setup();
    await screen.findByRole('cell', { name: 'ERP' });
    expect(screen.getByText('OK')).toBeVisible();
    expect(screen.getByText('SUCCESS')).toBeVisible();
    fireEvent.click(screen.getByRole('button', { name: /^Düzenle:/ }));
    fireEvent.change(screen.getByLabelText('Item Path'), { target: { value: 'result + status' } });
    fireEvent.change(screen.getByLabelText('Item Path Value 1'), { target: { value: ' OK |ACTIVE' } });
    fireEvent.click(screen.getByRole('button', { name: 'Değeri kaldır: 2' }));
    fireEvent.click(screen.getByRole('button', { name: 'Değer ekle' }));
    fireEvent.change(screen.getByLabelText('Item Path Value 2'), { target: { value: 'SUCCESS|ACTIVE' } });
    fireEvent.click(screen.getByRole('button', { name: 'Onaya gönder' }));
    await waitFor(() => expect(api).toHaveBeenCalledWith('/response-patterns/10', 'PUT', {
      clientId: 7, externalServiceId: 9, itemPath: 'result + status', itemPathValues: [' OK |ACTIVE','SUCCESS|ACTIVE'], version: 2,
    }));
    expect(await screen.findByText(/Talep onaya gönderildi/)).toBeVisible();
  });
  it('tracks value-only changes and can explicitly remove all values', async () => {
    const onEditingChange = vi.fn();
    const api = setup(true, async () => ({ operationId: 'proposal', requestId: 'proposal', status: 'PENDING_APPROVAL' }), onEditingChange);
    await screen.findByRole('cell', { name: 'ERP' });
    fireEvent.click(screen.getByRole('button', { name: /^Düzenle:/ }));
    fireEvent.change(screen.getByLabelText('Item Path Value 1'), { target: { value: 'NEW' } });
    expect(onEditingChange).toHaveBeenLastCalledWith({ dirty: true, busy: false });
    vi.spyOn(window, 'confirm').mockReturnValue(false);
    fireEvent.click(screen.getByRole('button', { name: 'Vazgeç' }));
    expect(screen.getByLabelText('Item Path Value 1')).toHaveValue('NEW');
    fireEvent.click(screen.getByRole('button', { name: 'Değeri kaldır: 2' }));
    fireEvent.click(screen.getByRole('button', { name: 'Değeri kaldır: 1' }));
    expect(screen.getByText('Yalnızca alan varlığı kontrol edilir.')).toBeVisible();
    fireEvent.click(screen.getByRole('button', { name: 'Onaya gönder' }));
    await waitFor(() => expect(api).toHaveBeenCalledWith('/response-patterns/10', 'PUT', expect.objectContaining({ itemPathValues: [] })));
    await screen.findByText(/Talep onaya gönderildi/);
  });

});
