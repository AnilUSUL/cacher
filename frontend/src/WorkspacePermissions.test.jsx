import { fireEvent, render, screen } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import CacheWorkspace from './CacheWorkspace.jsx';
import ChangePreview from './components/ChangePreview.jsx';

const rights = (update = false) => ({ pages: { cacheOperations: true, aiChat: true, approvals: update }, operations: { read: true, update, approve: false, reject: false } });
const record = { id: 7, version: 1, clientCode: 'ERP', serviceUsageId: 11, serviceCode: 'GIB', content: '{"ad":"Ali","items":[]}' };
function setup(domain = 'CACHE', permissions = rights()) {
  const value = { ...record, serviceCode: domain === 'CACHE' ? 'MERSIS' : 'GIB' };
  const api = vi.fn(async path => {
    if (path === '/conversations') return { id: '11111111-1111-4111-8111-111111111111', domain };
    if (path === '/chat') return { message: 'Kayıt bulundu.', records: [value], recordActions: { 7: 'UPDATE' } };
    if (path === '/cache/7') return value;
    if (path === '/previews') return { id: 'preview-1', cacheId: 7, beforeContent: value.content, afterContent: '{"edited":true}', reason: 'Düzeltme', expiresAt: '2030-01-01' };
    throw new Error('Unexpected API');
  });
  const props = { session: { username: 'reader' }, api, domain, permissions };
  const view = render(<CacheWorkspace {...props} />);
  return { ...view, props, api, value };
}
async function select() {
  fireEvent.change(screen.getByLabelText('Agent’a mesajınız'), { target: { value: 'Kaydı bul' } });
  fireEvent.click(screen.getByRole('button', { name: 'Gönder' }));
  fireEvent.click(await screen.findByRole('button', { name: /Kayıt #7/ }));
  await screen.findByLabelText('Mevcut response');
}
beforeEach(() => vi.stubGlobal('scrollTo', vi.fn()));

describe('Record permission gates', () => {
  it.each(['CACHE', 'OPERATIONS'])('renders %s records read-only, without drafts or write controls', async domain => {
    const { api, value } = setup(domain); await select();
    expect(screen.getByLabelText('Mevcut response')).toHaveAttribute('readonly');
    expect(JSON.parse(screen.getByLabelText('Mevcut response').value)).toEqual(JSON.parse(value.content));
    expect(screen.queryByLabelText('Yeni response (JSON)')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Değişiklik gerekçesi')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Karşılaştır ve gönder/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Değişikliği önizle' })).not.toBeInTheDocument();
    fireEvent.submit(screen.getByLabelText('Mevcut response').closest('form'));
    expect(api.mock.calls.some(([path]) => path.includes('previews'))).toBe(false);
  });
  it('denies missing permissions even when a workspace is mounted directly', () => {
    const { api } = setup('CACHE', null);
    expect(screen.getByRole('alert')).toHaveTextContent('görüntüleme yetkiniz bulunmuyor');
    expect(screen.queryByLabelText('Agent’a mesajınız')).not.toBeInTheDocument();
    expect(api).not.toHaveBeenCalled();
  });
  it('blocks update-only access without read permission', () => {
    const permissions = rights(true); permissions.operations.read = false;
    setup('CACHE', permissions);
    expect(screen.getByRole('alert')).toHaveTextContent('görüntüleme yetkiniz bulunmuyor');
    expect(screen.queryByLabelText('Agent’a mesajınız')).not.toBeInTheDocument();
  });
  it('allows any named registered service under common read permission', async () => {
    const { api } = setup();
    api.mockResolvedValueOnce({ id: '11111111-1111-4111-8111-111111111111', domain: 'CACHE' });
    api.mockResolvedValueOnce({ message: 'Kayıt bulundu.', records: [{ ...record, serviceCode: 'MERSIS' }, { ...record, id: 8, serviceCode: 'UNKNOWN' }] });
    fireEvent.change(screen.getByLabelText('Agent’a mesajınız'), { target: { value: 'bul' } });
    fireEvent.click(screen.getByRole('button', { name: 'Gönder' }));
    await screen.findByText('Kayıt bulundu.');
    expect(screen.getAllByRole('button', { name: /Kayıt #/ })).toHaveLength(2);
  });
  it('rejects a detail response for a different record id', async () => {
    const { api } = setup();
    api.mockImplementation(async path => path === '/conversations' ? { id: '11111111-1111-4111-8111-111111111111', domain: 'CACHE' } : path === '/chat' ? { message: 'Kayıt bulundu.', records: [record] } : { ...record, id: 8, serviceCode: 'MERSIS' });
    fireEvent.change(screen.getByLabelText('Agent’a mesajınız'), { target: { value: 'bul' } });
    fireEvent.click(screen.getByRole('button', { name: 'Gönder' }));
    fireEvent.click(await screen.findByRole('button', { name: /Kayıt #7/ }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Kayıt yanıtı doğrulanamadı');
    expect(screen.queryByLabelText('Mevcut response')).not.toBeInTheDocument();
  });
  it('discards a pending preview if update permission is revoked', async () => {
    const { props, rerender, api } = setup('CACHE', rights(true)); await select();
    fireEvent.change(screen.getByLabelText('Yeni response (JSON)'), { target: { value: '{"edited":true}' } });
    fireEvent.change(screen.getByLabelText('Değişiklik gerekçesi'), { target: { value: 'Düzeltme' } });
    fireEvent.click(screen.getByRole('button', { name: 'Değişikliği önizle' }));
    await screen.findByRole('button', { name: 'Onaya gönder' });
    rerender(<CacheWorkspace {...props} permissions={rights(false)} />);
    expect(screen.queryByRole('button', { name: 'Onaya gönder' })).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Yeni response (JSON)')).not.toBeInTheDocument();
    expect(api.mock.calls.some(([path]) => path.endsWith('/submit'))).toBe(false);
  });
  it('removes loaded record content when page access is revoked', async () => {
    const { props, rerender } = setup(); await select();
    const permissions = rights(); permissions.pages.aiChat = false;
    rerender(<CacheWorkspace {...props} permissions={permissions} />);
    expect(screen.queryByLabelText('Mevcut response')).not.toBeInTheDocument();
    expect(screen.getByRole('alert')).toHaveTextContent('görüntüleme yetkiniz bulunmuyor');
  });
  it('keeps a directly rendered preview closed without update permission', () => {
    const onConfirm = vi.fn();
    render(<ChangePreview pending={{ beforeContent: '{}', afterContent: '{}' }} onConfirm={onConfirm} />);
    expect(screen.getByRole('alert')).toHaveTextContent('güncelleme yetkiniz bulunmuyor');
    expect(screen.queryByRole('button')).not.toBeInTheDocument(); expect(onConfirm).not.toHaveBeenCalled();
  });
});
