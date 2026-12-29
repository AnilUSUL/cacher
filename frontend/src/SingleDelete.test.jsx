import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import StalenessWorkspace from './StalenessWorkspace.jsx';
import RequestPatternWorkspace from './RequestPatternWorkspace.jsx';
import ResponsePatternWorkspace from './ResponsePatternWorkspace.jsx';

import ClientWorkspace from './ClientWorkspace.jsx';
import ExternalServiceWorkspace from './ExternalServiceWorkspace.jsx';

const cases = [
  ['Client', ClientWorkspace, '/clients'], ['Service', ExternalServiceWorkspace, '/external-services'],
  ['Bayatlama', StalenessWorkspace, '/service-usages'], ['Request', RequestPatternWorkspace, '/request-patterns'],
  ['Response', ResponsePatternWorkspace, '/response-patterns'],
];
function setup(Component, { update = true, fail } = {}) {
  const client = { id: 7, code: 'ERP' }, service = { id: 9, code: 'GIB' };
  let rows = [1, 2, 3].map(id => ({ id, version: id + 10, code: 'ERP / GIB', name: 'Test', url: 'http://localhost:9090/query', client, externalService: service,
    cacheSeconds: 60, connectTimeout: 10, socketTimeout: 20, itemPath: `field${id}`, itemPathValues: ['OK'] }));
  const api = vi.fn(async (path, method = 'GET') => {
    if (method === 'DELETE') {
      const id = Number(path.match(/\/(\d+)\?/)[1]);
      await fail?.(id);
      return { operationId: 'proposal', requestId: 'proposal', status: 'PENDING_APPROVAL' };
    }
    if (path.endsWith('/options')) return { clients: [client], externalServices: [service] };
    return { content: rows, totalElements: rows.length, totalPages: 1, number: 0 };
  });
  render(<Component api={api} permissions={{ operations: { read: true, update } }} />);
  return api;
}
async function openConfirmation() {
  const button = await screen.findByRole('button', { name: 'Sil: ERP / GIB (#2)' });
  await waitFor(() => expect(button).toBeEnabled());
  fireEvent.click(button);
  return screen.findByRole('alertdialog');
}
describe.each(cases)('%s single deletion', (_, Component, endpoint) => {
  it('offers no bulk selection and deletes only the confirmed row with its version', async () => {
    const api = setup(Component);
    const dialog = await openConfirmation();
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Seçilenleri sil' })).not.toBeInTheDocument();
    expect(dialog).toHaveTextContent('ERP / GIB (#2) kaydı için silme talebi oluşturulacak.');
    if (endpoint === '/response-patterns') expect(dialog).toHaveTextContent('Item Path Value');
    expect(api.mock.calls.filter(([, method]) => method === 'DELETE')).toHaveLength(0);
    expect(screen.getByRole('button', { name: 'Filtrele' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Yeni kayıt' })).toBeDisabled();
    fireEvent.click(within(dialog).getByRole('button', { name: 'Silme talebini gönder' }));
    await screen.findByText(/silme talebi onaya gönderildi/);
    expect(api.mock.calls.filter(([, method]) => method === 'DELETE')).toEqual([[`${endpoint}/2?version=12`, 'DELETE']]);
    await waitFor(() => expect(screen.getAllByRole('button', { name: /^Sil:/ })).toHaveLength(3));
    expect(screen.getByRole('button', { name: 'Sil: ERP / GIB (#2)' })).toBeInTheDocument();
  });
  it('cancels without writing and blocks deletion while editing', async () => {
    const api = setup(Component);
    const dialog = await openConfirmation();
    fireEvent.click(within(dialog).getByRole('button', { name: 'Vazgeç' }));
    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
    fireEvent.click(screen.getAllByRole('button', { name: /^Düzenle:/ })[0]);
    for (const button of screen.getAllByRole('button', { name: /^Sil:/ })) expect(button).toBeDisabled();
    expect(api.mock.calls.every(([, method]) => !method || method === 'GET')).toBe(true);
  });
  it('hides deletion for readers', async () => {
    setup(Component, { update: false });
    await screen.findByRole('table');
    expect(screen.queryByRole('button', { name: /^Sil:/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument();
  });
  it.each([
    ['stale record', { status: 409 }], ['network uncertainty', { uncertain: true }], ['permission denied', { status: 403 }],
  ])('reports %s without retrying or deleting other rows', async (_, properties) => {
    const api = setup(Component, { fail: () => { throw Object.assign(new Error('İşlem başarısız.'), properties); } });
    const dialog = await openConfirmation();
    fireEvent.click(within(dialog).getByRole('button', { name: 'Silme talebini gönder' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('İşlem başarısız.');
    expect(api.mock.calls.filter(([, method]) => method === 'DELETE')).toEqual([[`${endpoint}/2?version=12`, 'DELETE']]);
    expect(screen.getAllByRole('button', { name: /^Sil:/ })).toHaveLength(3);
    if (properties.uncertain) {
      expect(screen.getByRole('alert')).toHaveTextContent('Onaylar ekranını kontrol edip listeyi yenileyin');
      for (const button of screen.getAllByRole('button', { name: /^Sil:/ })) expect(button).toBeDisabled();
      fireEvent.click(screen.getByRole('button', { name: 'Listeyi yenile' }));
      await waitFor(() => expect(screen.getByRole('button', { name: 'Sil: ERP / GIB (#2)' })).toBeEnabled());
    }
  });
  it('prevents duplicate submissions while deletion is pending', async () => {
    let finish;
    const api = setup(Component, { fail: () => new Promise(resolve => { finish = resolve; }) });
    const dialog = await openConfirmation();
    const confirm = within(dialog).getByRole('button', { name: 'Silme talebini gönder' });
    fireEvent.click(confirm); fireEvent.click(confirm);
    expect(api.mock.calls.filter(([, method]) => method === 'DELETE')).toHaveLength(1);
    expect(within(dialog).getByRole('button', { name: 'Vazgeç' })).toBeDisabled();
    await act(async () => finish());
    await screen.findByText(/silme talebi onaya gönderildi/);
  });
});
