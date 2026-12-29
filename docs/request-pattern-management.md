# Request kuralları

Silme talebi satırdaki **Sil** butonuyla tek kayıt için hazırlanır; checker onayında silinir. Çoklu seçim kutuları ve toplu silme bulunmaz. Silme talebi gönderilirken kayıt bilgileri gösterilir; vazgeçilirse istek gönderilmez. Sonucu belirsiz bir silme isteği otomatik tekrarlanmaz; tekrar işlem yapmadan önce liste yenilenmelidir.

Tanım Ekranları → Cacheleme Kuralları → Request ekranı, `request_key_pattern → cache_definition → service_usage → client_system / external_service` ilişkileriyle Client Code, External Service Code ve Item Path bilgilerini gösterir.

Her pattern ayrı satırdır. İki kod filtresi veritabanından doldurulan seçim alanlarıdır; bağımsız veya birlikte uygulanabilir. Liste ID azalan sırada, 25 kayıtlık sayfalama kullanır.

Yeni kayıt boş tablo satırı açar. Client Code ve External Service Code seçilir, Item Path girilir; satır sonundaki Onaya gönder ile onay talebi oluşturulur. Düzenle aynı satırdaki üç alanı değiştirir. Silme öncesi onay istenir. Kaydedilmemiş değişiklik varsa menü geçişi, çıkış, filtreleme, sayfalama, yenileme ve Vazgeç için uyarı gösterilir. Ağ/yazma hatasında taslak korunur; sonucu belirsiz istek otomatik tekrarlanmaz.

## İlişki ve kural davranışı

- Client–External Service çiftinin mevcut Bayatlama (`service_usage`) zorunludur. Yoksa önce oluşturulması istenir; süre/timeout değerleri otomatik üretilmez. Birden fazla kullanım tanımı varsa belirsizlik nedeniyle 409 döner.
- Yeni kayıt, kullanımın ID’si en küçük mevcut `cache_definition` kaydına bağlanır. Yoksa bu kullanım için bir cache tanımı oluşturulur. Runtime zaten kullanıma bağlı tüm tanımların request kurallarını birlikte değerlendirir.
- Aynı Client/servis çiftinde güncelleme mevcut cache tanımını korur. Çift değişirse hedef kullanımın mevcut/oluşturulan tanımına taşınır.
- Yeni kayıtta `pattern_order=1`: `kimlikTipi + kimlikNo` ifadesinin sırası korunur. Güncelleme mevcut `pattern_order`, item type, region ve XML namespace değerlerini değiştirmez.
- Item Path, runtime’daki aynı alan yolu sözdizimiyle doğrulanır: `kimlikTipi + kimlikNo`, `sorgu.kimlikNo`. Boş ifade, yinelenen alan veya bozuk sözdizimi 400 döner.
- Silme yalnızca seçilen request pattern kaydını kaldırır; cache tanımı, response kuralları ve cache kayıtları korunur.
- Request veya response kuralları eksikse proxy cache kullanmaz ve dış servise gider. Bu ekran response kuralı oluşturmaz.
- Kural değişikliği mevcut cache verilerini otomatik temizlemez. Yeni requestler güncel kurallarla değerlendirilir.

## Yetki ve API

Listeleme ve seçenekler `cache-records:read`, yazma işlemleri ayrıca `cache-records:update` gerektirir. Tanımlar doğrudan kaydedilmez; maker-checker talebi oluşturulur. Backend’de yetki ve sürüm kontrolleri uygulanır; yazma işlemleri proxy ile aynı dış servis → kullanım kilit sırasını izler.

Tüm yollar `/api/v1/agent/request-patterns` altında Bearer RPT kullanır:

| Metot | Yol | İşlem |
|---|---|---|
| GET | `?clientId=1&externalServiceId=2&page=0` | Opsiyonel filtreler ve sayfalama |
| GET | `/options` | Client ve servis seçenekleri |
| POST | boş | Ekleme talebi, 202 |
| PUT | `/{id}` | Güncelleme talebi, 202 |
| DELETE | `/{id}?version=0` | Silme talebi, 202 |

POST örneği: `{"clientId":1,"externalServiceId":2,"itemPath":"kimlikTipi + kimlikNo"}`.
PUT için listeden alınan `version` eklenir. Eski sürüm 409, bulunamayan kayıt 404 döner.

Yeni SQL migration gerekmez. Backend yeniden başlatılmalı; frontend bağımsız derlenir.

## Onay sonucu

POST/PUT/DELETE artık **202 Accepted** ve `{operationId, requestId, status, operationType}` döner. Hedef tablo onaydan önce değişmez. İsteğe bağlı `X-Operation-Id` UUID başlığı aynı talebin tekrar oluşturulmasını engeller; frontend yazma çağrılarında bu başlığı gönderir. Sonucu belirsiz istek otomatik tekrarlanmaz; Onaylar ekranından kontrol edilir. Maker `cache-records:read` + `update`, checker ayrıca `approve` veya `reject` izni kullanır. Kendi talebine karar verilemez. Onayda kayıt sürümü ve ilişkili tanımlar yeniden kontrol edilir; çakışma varsa işlem uygulanmaz. Ayrıntılar: [Maker-checker](maker-checker.md).
