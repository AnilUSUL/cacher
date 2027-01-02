import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import CacheWorkspace from './CacheWorkspace.jsx';

const permissions = { pages: { cacheOperations: true, aiChat: true, approvals: true }, operations: { read: true, update: true, approve: false, reject: false } };
const gib = { id: 7, version: 1, clientCode: 'ERP', serviceUsageId: 11, serviceCode: 'GIB', content: '{"items":[]}' };
const mersis = { id: 8, version: 1, clientCode: 'ERP', serviceUsageId: 11, serviceCode: 'MERSIS', content: '{"name":"Example"}' };
function setup(rights = permissions, action = 'VIEW') {
  const api = vi.fn(async path => {
    if (path === '/conversations') return { id: '11111111-1111-4111-8111-111111111111', domain: 'OPERATIONS' };
    if (path === '/chat') return { message: 'Kayıtlar bulundu.', records: [gib, mersis], recordActions: { 7: action, 8: action } };
    if (path === '/cache/7') return gib;
    if (path === '/cache/8') return mersis;
    throw new Error('Unexpected API');
  });
  const props = { domain: 'OPERATIONS', session: { username: 'user' }, api, permissions: rights };
  return { ...render(<CacheWorkspace {...props} />), props, api };
}
async function send() {
  fireEvent.change(screen.getByLabelText('Agent’a mesajınız'), { target: { value: 'İşlem yapmak istiyorum' } });
  fireEvent.click(screen.getByRole('button', { name: 'Gönder' }));
  await screen.findByText('Kayıtlar bulundu.');
}
async function select(id) {
  fireEvent.click(screen.getByRole('button', { name: new RegExp(`Kayıt #${id}`) }));
  await screen.findByLabelText('Mevcut response');
}

describe('Unified Cache Operasyonları', () => {
  it('opens requested VIEW read-only even for an editor and does not prepare a draft', async () => {
    const { api } = setup(); await send(); await select(7);
    expect(screen.queryByLabelText('Yeni response (JSON)')).not.toBeInTheDocument();
    expect(JSON.parse(screen.getByLabelText('Mevcut response').value).items).toEqual([]);
    expect(screen.queryByRole('button', { name: 'Değişikliği önizle' })).not.toBeInTheDocument();
    expect(api.mock.calls.some(([path]) => path.includes('previews'))).toBe(false);
  });
  it('applies the common read-only permission to both GIB and MERSIS', async () => {
    const rights = structuredClone(permissions); rights.operations.update = false;
    setup(rights, 'UPDATE'); await send(); await select(7);
    expect(screen.queryByLabelText('Yeni response (JSON)')).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '← Sohbete dön' }));
    await select(8);
    expect(screen.queryByLabelText('Yeni response (JSON)')).not.toBeInTheDocument();
  });
  it('offers GIB and MERSIS under the same common permission', async () => {
    setup(permissions, 'UPDATE'); await send();
    expect(screen.getByRole('button', { name: /GIB · Kayıt #7/ })).toBeVisible();
    expect(screen.getByRole('button', { name: /MERSIS · Kayıt #8/ })).toBeVisible();
  });
  it('can switch the same selected record from VIEW to UPDATE through chat', async () => {
    const { api } = setup(); await send(); await select(7);
    fireEvent.click(screen.getByRole('button', { name: '← Sohbete dön' }));
    api.mockResolvedValueOnce({ message: 'Güncelleme için seçin.', records: [gib], recordActions: { 7: 'UPDATE' } });
    fireEvent.change(screen.getByLabelText('Agent’a mesajınız'), { target: { value: 'Bu kaydı güncellemek istiyorum' } });
    fireEvent.click(screen.getByRole('button', { name: 'Gönder' }));
    await screen.findByText('Güncelleme için seçin.'); await select(7);
    expect(screen.getByLabelText('Yeni response (JSON)')).toBeVisible();
  });
  it('clears conversation content when update permission is revoked', async () => {
    const { props, rerender } = setup(); await send();
    const rights = structuredClone(permissions); rights.operations.update = false;
    rerender(<CacheWorkspace {...props} permissions={rights} />);
    expect(screen.queryByText('Kayıtlar bulundu.')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Kayıt #/ })).not.toBeInTheDocument();
    expect(screen.getByLabelText('Agent’a mesajınız')).toBeVisible();
  });
});
