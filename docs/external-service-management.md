# Dış Servis

Tanım Ekranları → Dış Servis, `external_service` tablosundaki Code, Name ve URL alanlarını listeler. Code filtresi büyük/küçük harf ayrımı yapmadan metni içeren kayıtları bulur. Boş filtre tüm kayıtları getirir. Liste ID azalan sırada, sayfa başına 25 kayıttır.

Tablo başlığının sağındaki **+** boş bir satır açar. **Düzenle** seçilen satırı açar; ekleme ve güncellemeler satırdaki **Onaya gönder** ile talep oluşturur. Değişiklik farklı bir yetkili onayladığında uygulanır. Her satırdaki **Sil** butonu yalnızca ilgili kayıt için silme talebini onaya gönderme ekranını açar. Çoklu seçim ve toplu silme bulunmaz. Silinemeyen kayıt korunur ve nedeni gösterilir. Kaydedilmemiş değişiklik varken filtreleme, sayfalama, yenileme veya ekrandan çıkışta uyarı verilir.

Mevcut `cache-records:read` izni listeleme; ayrıca `cache-records:update` ekleme, güncelleme ve silme için gerekir. Backend kontrolleri uygulanır. Yalnızca görüntüleme yetkisi olan kullanıcılar ekleme, düzenleme ve silme kontrollerini göremez.

- Aynı Code ile ikinci servis oluşturulamaz.
- Silme talebi onaya gönderilirken kayıt sürümü ve bağlı bayatlama (`service_usage`) kayıtları kontrol edilir. Bağlı kayıt varsa **409 `SERVICE_IN_USE`** açıklaması hata bilgi kutusunda gösterilir; onay talebi oluşturulmaz ve ilişkili veriler korunur. İlişki yoksa talep oluşturulur ve checker onayında silinir. Onay beklerken yeni bir bayatlama kaydı eklenirse checker onayındaki tekrar kontrol silmeyi engeller.
- Sürüm kontrolü eski ekran verisiyle değişiklik yapılmasını engeller; çakışmalar 409 döner.
- Güncelleme, `description`, `external_system_id`, `service_type` ve `soap_action` alanlarını korur.
- Code değişikliği sonraki proxy çağrılarında yeni kodun kullanılmasını gerektirir. Geçmiş loglardaki kodlar değiştirilmez.
- URL güncellemesi sonraki dış servis çağrılarına uygulanır; mevcut cache kayıtları otomatik temizlenmez, geçerli cache yanıtları kullanılmaya devam eder.

## API

`/api/v1/agent/external-services` altında Bearer RPT ile:

| Metot | Yol | İşlem |
|---|---|---|
| GET | `?code=GIB&page=0` | Opsiyonel Code filtresi, sayfalama |
| POST | boş | Ekleme talebi, 202 |
| PUT | `/{id}` | Güncelleme talebi, 202 |
| DELETE | `/{id}?version=0` | İlişki yoksa silme talebi, 202; bağlı bayatlama kaydı varsa 409 `SERVICE_IN_USE` |

POST örneği: `{"code":"GIB","name":"Gelir İdaresi","url":"http://localhost:9090/gib/query"}`.
PUT için listeden alınan `version` da gönderilir. Mevcut sohbet araçlarının `/services` API’si değişmez.

Backend ve frontend birlikte güncellenmelidir; V14 migration onay kayıtlarını tanım işlemleri için genişletir. Mevcut backend yönetim API’leri kullanılır. Sonucu belirsiz kalan yazma isteği otomatik tekrarlanmaz; yeniden işlem yapmadan önce liste yenilenmelidir.

## Onay sonucu

Geçerli POST/PUT/DELETE istekleri **202 Accepted** ve `{operationId, requestId, status, operationType}` döner. Hedef tablo onaydan önce değişmez. İsteğe bağlı `X-Operation-Id` UUID başlığı aynı talebin tekrar oluşturulmasını engeller; frontend yazma çağrılarında bu başlığı gönderir. Sonucu belirsiz istek otomatik tekrarlanmaz; Onaylar ekranından kontrol edilir. Maker `cache-records:read` + `update`, checker ayrıca `approve` veya `reject` izni kullanır. Kendi talebine karar verilemez. Onayda kayıt sürümü ve ilişkili tanımlar yeniden kontrol edilir; çakışma varsa işlem uygulanmaz. Ayrıntılar: [Maker-checker](maker-checker.md).
