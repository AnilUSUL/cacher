import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import ExternalServiceWorkspace from './ExternalServiceWorkspace.jsx';

const row = { id: 7, version: 2, code: 'ERP', name: 'ERP Sistemi', url: 'http://localhost:9090/query' };
function setup(update = true, mutate = async () => row, onEditingChange) {
  const api = vi.fn(async (path, method = 'GET', body) => method !== 'GET' ? mutate(path, method, body)
    : { content: [row], totalElements: 1, totalPages: 1, number: 0 });
  render(<ExternalServiceWorkspace api={api} permissions={{ operations: { read: true, update } }} onEditingChange={onEditingChange} />);
  return api;
}
afterEach(() => vi.restoreAllMocks());
describe('Dış Servis', () => {
  it('lists Code, Name and URL and filters by Code', async () => {
    const api = setup();
    await screen.findByRole('cell', { name: 'ERP Sistemi' });
    expect(screen.getByRole('columnheader', { name: 'Code' })).toBeVisible();
    expect(screen.getByRole('columnheader', { name: 'Name' })).toBeVisible();
    expect(screen.getByRole('cell', { name: 'http://localhost:9090/query' })).toBeVisible();
    fireEvent.change(screen.getByLabelText('Code'), { target: { value: 'ER' } });
    fireEvent.click(screen.getByRole('button', { name: 'Filtrele' }));
    await waitFor(() => expect(api).toHaveBeenCalledWith('/external-services?page=0&code=ER'));
  });
  it('readers cannot mutate records', async () => {
    setup(false);
    await screen.findByRole('cell', { name: 'ERP' });
    expect(screen.queryByRole('button', { name: 'Yeni kayıt' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^Düzenle:/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^Sil:/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument();
  });
  it('does not mark filters as unsaved edits', async () => {
    const onEditingChange = vi.fn();
    setup(true, async () => row, onEditingChange);
    await screen.findByRole('cell', { name: 'ERP' });
    fireEvent.change(screen.getByLabelText('Code'), { target: { value: 'ER' } });
    expect(onEditingChange).toHaveBeenLastCalledWith({ dirty: false, busy: false });
    const event = new Event('beforeunload', { cancelable: true });
    window.dispatchEvent(event);
    expect(event.defaultPrevented).toBe(false);
  });
});
