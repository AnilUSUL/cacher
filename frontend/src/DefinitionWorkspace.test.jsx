import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import ClientWorkspace from './ClientWorkspace.jsx';
import ExternalServiceWorkspace from './ExternalServiceWorkspace.jsx';

const rows = [{ id: 7, version: 2, code: 'ERP', name: 'ERP Sistemi', url: 'http://localhost:9090/query' },
  { id: 8, version: 3, code: 'CRM', name: 'CRM Sistemi', url: 'http://localhost:9090/crm' }];
const enter = (label, value) => fireEvent.change(screen.getByLabelText(label), { target: { value } });
afterEach(() => vi.restoreAllMocks());
describe.each([
  { Component: ClientWorkspace, endpoint: '/clients', service: false },
  { Component: ExternalServiceWorkspace, endpoint: '/external-services', service: true },
])('$endpoint definition editing', ({ Component, endpoint, service }) => {
  function setup(mutate = async () => ({ operationId: 'proposal', requestId: 'proposal', status: 'PENDING_APPROVAL' })) {
    const onEditingChange = vi.fn();
    const api = vi.fn(async (path, method = 'GET', body) => method === 'GET'
      ? { content: rows, totalElements: 2, totalPages: 1, number: 0 } : mutate(path, method, body));
    render(<Component api={api} permissions={{ operations: { read: true, update: true } }} onEditingChange={onEditingChange} />);
    return { api, onEditingChange };
  }
  it('creates through the header plus and saves an inline row', async () => {
    const { api, onEditingChange } = setup();
    const add = await screen.findByRole('button', { name: 'Yeni kayıt' });
    expect(add.closest('thead')).not.toBeNull();
    fireEvent.click(add);
    const editor = screen.getByRole('row', { name: 'Yeni kayıt' });
    expect(within(editor).getByLabelText('Kayıt Code')).toHaveValue('');
    enter('Kayıt Code', 'NEW'); enter('Kayıt Name', 'Yeni tanım');
    if (service) enter('Kayıt URL', 'https://example.test/query');
    expect(onEditingChange).toHaveBeenLastCalledWith({ dirty: true, busy: false });
    expect(api.mock.calls.every(([, method]) => !method || method === 'GET')).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Onaya gönder' }));
    await screen.findByText(/Talep onaya gönderildi/);
    expect(api).toHaveBeenCalledWith(endpoint, 'POST', { code: 'NEW', name: 'Yeni tanım', ...(service ? { url: 'https://example.test/query' } : {}) });
    await waitFor(() => expect(onEditingChange).toHaveBeenLastCalledWith({ dirty: false, busy: false }));
  });
  it('updates with the original version, preserving unchanged fields', async () => {
    const { api } = setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Düzenle: ERP' }));
    expect(screen.getByRole('button', { name: 'Onaya gönder' })).toBeDisabled();
    enter('Kayıt Name', 'Yeni isim');
    expect(screen.getByRole('button', { name: 'Yeni kayıt' })).toBeDisabled();
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Sil: CRM (#8)' })).toBeDisabled();
    fireEvent.click(screen.getByRole('button', { name: 'Onaya gönder' }));
    await screen.findByText(/Talep onaya gönderildi/);
    expect(api).toHaveBeenCalledWith(`${endpoint}/7`, 'PUT', { version: 2, code: 'ERP', name: 'Yeni isim', ...(service ? { url: rows[0].url } : {}) });
  });
  it('warns on discarding edits and browser exit', async () => {
    const { api } = setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Düzenle: ERP' }));
    enter('Kayıt Name', 'Taslak');
    const event = new Event('beforeunload', { cancelable: true }); window.dispatchEvent(event);
    expect(event.defaultPrevented).toBe(true);
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
    fireEvent.click(screen.getByRole('button', { name: 'Listeyi yenile' }));
    expect(confirm).toHaveBeenCalled();
    expect(screen.getByLabelText('Kayıt Name')).toHaveValue('Taslak');
    expect(api).toHaveBeenCalledTimes(1);
    confirm.mockReturnValue(true);
    fireEvent.click(screen.getByRole('button', { name: 'Listeyi yenile' }));
    await screen.findByRole('cell', { name: 'ERP Sistemi' });
    expect(screen.queryByLabelText('Kayıt Name')).not.toBeInTheDocument();
  });
  it('keeps failed edits and prevents retrying uncertain writes until refresh', async () => {
    const { api } = setup(async () => { throw Object.assign(new Error('Bağlantı kesildi'), { uncertain: true }); });
    fireEvent.click(await screen.findByRole('button', { name: 'Düzenle: ERP' }));
    enter('Kayıt Name', 'Taslak');
    fireEvent.click(screen.getByRole('button', { name: 'Onaya gönder' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('listeyi yenileyin');
    expect(screen.getByLabelText('Kayıt Name')).toHaveValue('Taslak');
    expect(screen.getByRole('button', { name: 'Onaya gönder' })).toBeDisabled();
    fireEvent.submit(screen.getByRole('button', { name: 'Onaya gönder' }).closest('form'));
    expect(api.mock.calls.filter(([, method]) => method === 'PUT')).toHaveLength(1);
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    fireEvent.click(screen.getByRole('button', { name: 'Listeyi yenile' }));
    await waitFor(() => expect(screen.getByRole('button', { name: 'Yeni kayıt' })).toBeEnabled());
  });
  it('reports linked records without deleting another row', async () => {
    const { api } = setup(async () => { throw Object.assign(new Error('Kayıt başka bir tanımla ilişkili.'), { status: 409 }); });
    fireEvent.click(await screen.findByRole('button', { name: 'Sil: CRM (#8)' }));
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Seçilenleri sil' })).not.toBeInTheDocument();
    expect(api.mock.calls.filter(([, method]) => method === 'DELETE')).toHaveLength(0);
    expect(screen.getByRole('alertdialog')).toHaveTextContent('CRM (#8) kaydı için silme talebi oluşturulacak.');
    fireEvent.click(screen.getByRole('button', { name: 'Silme talebini gönder' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Kayıt başka bir tanımla ilişkili.');
    expect(api.mock.calls.filter(([, method]) => method === 'DELETE')).toEqual([[`${endpoint}/8?version=3`, 'DELETE']]);
    expect(screen.getByRole('cell', { name: 'CRM Sistemi' })).toBeVisible();
    expect(screen.getByRole('cell', { name: 'ERP Sistemi' })).toBeVisible();
  });
  if (service) it('rejects non-http service URLs without sending a write', async () => {
    const { api } = setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Düzenle: ERP' }));
    enter('Kayıt URL', 'ftp://example.test/query');
    fireEvent.click(screen.getByRole('button', { name: 'Onaya gönder' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('http:// veya https://');
    expect(api.mock.calls.every(([, method]) => !method || method === 'GET')).toBe(true);
  });
});
