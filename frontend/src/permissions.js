export const domains = [
  { id: 'CACHE', key: 'cache', title: 'Cache kaydı' },
];

// Permissions come exclusively from the backend's validated RPT; never from roles.
export function operationAccess(permissions) {
  const read = permissions?.operations?.read === true;
  const update = read && permissions?.operations?.update === true;
  return { read, update, approve: update && permissions?.operations?.approve === true,
    reject: update && permissions?.operations?.reject === true };
}
export function accessFor(permissions, domain = 'OPERATIONS') {
  const page = ['OPERATIONS', 'CACHE'].includes(domain) && permissions?.pages?.cacheOperations === true;
  const actions = operationAccess(permissions);
  return { page, read: page && actions.read, update: page && actions.update };
}
export function menuAccess(permissions) {
  const actions = operationAccess(permissions);
  return { cache: actions.read && permissions?.pages?.cacheOperations === true,
    ai: actions.read && permissions?.pages?.aiChat === true,
    approvals: actions.update && permissions?.pages?.approvals === true };
}
export function verifiedPermissions(value) {
  if (!value || ['read', 'update', 'approve', 'reject'].some(key => typeof value.operations?.[key] !== 'boolean')
    || ['cacheOperations', 'aiChat', 'approvals'].some(key => typeof value.pages?.[key] !== 'boolean')) {
    throw new Error('İzin bilgileri alınamadı. Lütfen tekrar deneyin.');
  }
  return value;
}

export function verifiedSession(value) {
  if (!value || typeof value.subject !== 'string' || !value.subject.trim()
    || typeof value.issuer !== 'string' || !value.issuer.trim()
    || !Number.isFinite(Date.parse(value.expiresAt))) {
    throw new Error('Oturum bilgisi doğrulanamadı. Lütfen tekrar deneyin.');
  }
  return { ...value, username: typeof value.username === 'string' && value.username.trim() ? value.username : value.subject };
}
