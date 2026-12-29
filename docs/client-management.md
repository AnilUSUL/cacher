# Client

Tanım Ekranları → Client, `client_system` tablosundaki Code ve Name alanlarını listeler. Code filtresi büyük/küçük harf ayrımı yapmadan metni içeren kayıtları arar. Boş filtre tüm kayıtları getirir. Liste ID azalan sırada, sayfa başına 25 kayıttır.

Tablo başlığının sağındaki **+** boş bir satır açar. **Düzenle** seçilen satırı açar; ekleme ve güncellemeler satırdaki **Onaya gönder** ile talep oluşturur. Değişiklik farklı bir yetkili onayladığında uygulanır. Her satırdaki **Sil** butonu yalnızca ilgili kayıt için silme talebini onaya gönderme ekranını açar. Çoklu seçim ve toplu silme bulunmaz. Silinemeyen kayıt korunur ve nedeni gösterilir. Kaydedilmemiş değişiklik varken filtreleme, sayfalama, yenileme veya ekrandan çıkışta uyarı verilir.

Silme talebi onaya gönderilirken backend, kayıt sürümünü ve bağlı bayatlama (`service_usage`) kayıtlarını kontrol eder. Bağlı kayıt varsa **409 `CLIENT_IN_USE`** açıklaması kullanıcıya hata bilgi kutusunda gösterilir; onay talebi oluşturulmaz, Client ve ilişkili kayıtlar korunur. İlişki yoksa talep oluşturulur ve checker onayında silinir. Onay beklerken yeni bir bayatlama kaydı eklenmesine karşı ilişkiler checker onayında da tekrar kontrol edilir. Code değişikliği sonraki servis çağrılarında yeni kodun kullanılmasını gerektirir. Geçmiş `request_log` kayıtlarındaki kodlar değiştirilmez.

Mevcut `cache-records:read` izniyle listeleme yapılabilir; ekleme, güncelleme ve silme için ayrıca `cache-records:update` gerekir. Yetkiler backend tarafında da kontrol edilir. Yalnızca görüntüleme yetkisi olan kullanıcılar ekleme, düzenleme ve silme kontrollerini göremez.

## API

`/api/v1/agent/clients` altında Bearer RPT ile:

| Metot | Yol | İşlem |
|---|---|---|
| GET | `?code=ERP&page=0` | Opsiyonel Code filtresi, sayfalama |
| POST | boş | Ekleme talebi, 202 |
| PUT | `/{id}` | Güncelleme talebi, 202 |
| DELETE | `/{id}?version=0` | İlişki yoksa silme talebi, 202; bağlı bayatlama kaydı varsa 409 `CLIENT_IN_USE` |

POST gövdesi `{"code":"ERP","name":"ERP Sistemi"}`. PUT gövdesinde ayrıca listeden alınan `version` bulunur. Eski sürümle güncelleme/silme 409 döner. Bağlı kayıt veya kod çakışması 409, bulunamayan kayıt 404, geçersiz alanlar 400 döner.

Backend ve frontend birlikte güncellenmelidir; V14 migration onay kayıtlarını tanım işlemleri için genişletir. Mevcut backend yönetim API’leri kullanılır. Sonucu belirsiz kalan yazma isteği otomatik tekrarlanmaz; yeniden işlem yapmadan önce liste yenilenmelidir.

## Onay sonucu

Geçerli POST/PUT/DELETE istekleri **202 Accepted** ve `{operationId, requestId, status, operationType}` döner. Hedef tablo onaydan önce değişmez. İsteğe bağlı `X-Operation-Id` UUID başlığı aynı talebin tekrar oluşturulmasını engeller; frontend yazma çağrılarında bu başlığı gönderir. Sonucu belirsiz istek otomatik tekrarlanmaz; Onaylar ekranından kontrol edilir. Maker `cache-records:read` + `update`, checker ayrıca `approve` veya `reject` izni kullanır. Kendi talebine karar verilemez. Onayda kayıt sürümü ve ilişkili tanımlar yeniden kontrol edilir; çakışma varsa işlem uygulanmaz. Ayrıntılar: [Maker-checker](maker-checker.md).
