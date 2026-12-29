# Bayatlama

Silme talebi satırdaki çöp kutusu ikonuyla tek kayıt için hazırlanır; checker onayında silinir. Çoklu seçim kutuları ve toplu silme bulunmaz. **Silme talebini gönder** seçildiğinde kayıt sürümü ve ilişkiler kontrol edilir. İlişkili `response_cache` veya `cache_definition` kaydı varsa hangi ilişkilerin bulunduğunu açıklayan hata bilgi kutusu gösterilir; hiçbir onay talebi oluşturulmaz ve hiçbir kayıt silinmez. Boş bir `cache_definition` kaydı da ilişki sayılır. İlişki yoksa talep onaya gönderilir. Vazgeçilirse istek gönderilmez. Sonucu belirsiz bir silme isteği otomatik tekrarlanmaz; tekrar işlem yapmadan önce liste yenilenmelidir.

Tanım Ekranları → Cacheleme Kuralları → Bayatlama, `service_usage` kayıtlarını veritabanından listeler. Client, External Service, Cache Süresi, Connection Timeout ve Socket Timeout kolonlarını gösterir. İsim ve kod bilgileri ilişkili `client_system` ve `external_service` tablolarından gelir.

Client ve External Service filtreleri bağımsız ve opsiyoneldir. Sonuçlar ID azalan sırada, sayfa başına 25 kayıt olarak gelir. Yeni kayıt, tablonun başında boş bir satır açar. Düzenle, ilgili satırı giriş alanlarına dönüştürür. Satırın sonundaki Onaya gönder bir onay talebi oluşturur; Vazgeç düzenlemeyi kapatır. Aynı anda tek satır düzenlenir. Silme öncesi onay ve başarılı/hatalı işlem bilgi kutuları bulunur.

Kaydedilmemiş değişiklik varsa menü değiştirme, çıkış yapma, filtreleme, sayfalama, listeyi yenileme ve Vazgeç işlemleri iptal onayı ister. Kaydetme hatasında taslak korunur. Sayfayı yenileme veya sekmeyi kapatmada tarayıcının standart uyarısı gösterilir; bu uyarının metnini tarayıcı belirler. Kayıt işlemi sürerken menü geçişi ve çıkış engellenir.

Görüntüleme için mevcut `cache-records:read`, ekleme/güncelleme/silme için read ile birlikte `cache-records:update` izni gerekir. Kontroller backend’de de uygulanır. Tanım işlemleri de maker-checker sürecindedir. İşlem Tipi kolonu talebin geldiği ekranı gösterir.

## Alanlar ve ilişkiler

- `retention_interval_duration`: Cache süresi, saniye. Yeni/düzenlenen kayıtta 0–3.153.600.000 aralığında zorunludur. 0, cache yanıtının yeniden kullanılmasını kapatır. Süre değişimi bağlı ortak cache’in geçerliliğini de etkiler; `created_at` yenilenmez.
- `connect_timeout`, `socket_timeout`: Opsiyonel, negatif olmayan tamsayılar. Ekran bu tanım değerlerini saklar. Dış servis istemcisi mevcut `cacher.http` yapılandırmasını kullanmaya devam eder; satırdaki timeout değerlerinin runtime’a uygulanması bu ekran değişikliğinin kapsamında değildir. Birimleri henüz kesinleştirilmediğinden ekranda birim varsayılmaz.
- Aynı Client/External Service çifti için ikinci tanım açılması 409 ile engellenir. Var olan kayıt düzenlenebilir. Tarih, durum ve diğer gizli alanlar düzenlemede korunur; yeni tanımın tarih sınırları boş bırakılır.
- Cache veya cache tanımı tarafından kullanılan kayıtlar silinemez, Client/External Service ilişkileri değiştirilemez. Süre alanları düzenlenebilir. İlişkili veriler otomatik silinmez; kullanıcıya 409 `USAGE_IN_USE` açıklaması gösterilir.
- Güncelleme ve silmede `version` gerekir. Eski sürümle işlem 409 `USAGE_CHANGED` döndürür. Önce dış servis satırları, ardından kullanım satırı kilitlenir; proxy/temizlik kilit sırası korunur.

Yeni kullanım eklenmesi otomatik cache pattern oluşturmaz. Cache kullanımı için ayrıca request ve response pattern tanımları gerekir.

## API

Tüm yollar `/api/v1/agent/service-usages` altındadır ve Bearer RPT gerektirir:

| Metot | Yol | İşlem |
|---|---|---|
| GET | `?clientId=...&externalServiceId=...&page=0` | Filtreli liste; filtreler opsiyonel |
| GET | `/options` | Client ve External Service seçenekleri |
| POST | `/` (son slash olmadan) | Ekleme talebi, HTTP 202 |
| PUT | `/{id}` | Güncelleme talebi, 202 |
| DELETE | `/{id}?version=...` | İlişki yoksa silme talebi, HTTP 202; ilişkili kayıt varsa HTTP 409 `USAGE_IN_USE` |

Örnek güncelleme gövdesi:

```json
{
  "clientId": 1,
  "externalServiceId": 2,
  "cacheSeconds": 86400,
  "connectTimeout": 5000,
  "socketTimeout": 30000,
  "version": 0
}
```

POST için `version` gönderilmez. ID değerleri `/options` sonucundan seçilir. Formdaki örnek timeout sayıları birim tanımlamaz.

Yeni SQL migration gerekmez. Backend yeniden başlatılmalı; frontend bağımsız derlenip çalıştırılmalıdır.

## Onay sonucu

Geçerli POST/PUT/DELETE istekleri **202 Accepted** ve `{operationId, requestId, status, operationType}` döner. Hedef tablo onaydan önce değişmez. DELETE, onay talebi oluşturulmadan önce aynı transaction içinde dış servis ve bayatlama kaydını kilitler; sürümünü ve ilişkili `response_cache`/`cache_definition` kayıtlarını kontrol eder. İlişki varsa **409 `USAGE_IN_USE`** döner; hata mesajı yalnızca bulunan ilişki türlerini belirtir. İsteğe bağlı `X-Operation-Id` UUID başlığı aynı talebin tekrar oluşturulmasını engeller; frontend yazma çağrılarında bu başlığı gönderir. Sonucu belirsiz istek otomatik tekrarlanmaz; Onaylar ekranından kontrol edilir. Maker `cache-records:read` + `update`, checker ayrıca `approve` veya `reject` izni kullanır. Kendi talebine karar verilemez. Checker onayında da kayıt sürümü ve ilişkiler yeniden kontrol edilir: talep beklerken yeni bir ilişki eklenirse silme uygulanmaz. Ayrıntılar: [Maker-checker](maker-checker.md).
