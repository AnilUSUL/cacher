export const operationTypes = {
  CACHE_CONTENT: 'Cache İçeriği Güncelleme',
  CLIENT_DEFINITION: 'Client',
  EXTERNAL_SERVICE_DEFINITION: 'Dış Servis',
  STALENESS_DEFINITION: 'Bayatlama',
  REQUEST_TEMPLATE: 'İstek Şablonu',
  RESPONSE_TEMPLATE: 'Yanıt Şablonu',
  CACHE_WIZARD: 'Wizard',
};
export const definitionRequest = row => !!row?.operationType && row.operationType !== 'CACHE_CONTENT';
export function verifySubmission(value) {
  if (!value || typeof value.requestId !== 'string' || !value.requestId || value.operationId !== value.requestId
      || !['PENDING_APPROVAL', 'APPROVED', 'REJECTED', 'EXPIRED', 'STALE'].includes(value.status)) {
    throw Object.assign(new Error('Onay talebinin sonucu doğrulanamadı. Onaylar ekranından kontrol edin.'), { uncertain: true });
  }
  return value;
}
