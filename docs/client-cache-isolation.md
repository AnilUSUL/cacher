# Client bazlı cache ayrımı

Cache kimliği `(service_usage_id, cache_key)` çiftidir. `response_cache.id` primary key olarak kalır. Request şablonunun ürettiği alan değerleri `|` ile birleştirilir; client kodu veya service usage ID anahtar metnine eklenmez.

Aynı servise aynı anahtarla gelen ERP ve CRM farklı service usage ve cache ID kullanır. Her client'ın ilk çağrısı MISS, aynı client'ın sonraki geçerli çağrıları HIT olur. Bir client'ın süresi, yenilemesi, temizliği ve onaylanan içerik değişikliği diğer client'ın cache kaydını etkilemez.

## Arama ve onay

`POST /api/v1/agent/cache/search`:

```json
{"clientCode":"ERP","serviceCode":"GIB","requestContent":"{\"kimlikTipi\":6,\"kimlikNo\":\"12300098706\"}"}
```

Client kodları `GET /api/v1/agent/client-codes`, servis kodları `GET /api/v1/agent/services` ile listelenir. İstek logları seçilen client ve servis kapsamında `query_date DESC, id DESC` sırasıyla aranır; en güncel eşleşmenin cache bağlantısı kullanılır. Log farklı client veya servisin cache kaydına bağlıysa hata döner, başka kayda geri dönülmez.

Cache yanıtı `clientCode` ve `serviceUsageId` içerir. AI aracında da `clientCode` zorunludur. Model, client belirtilmeden arama yapamaz. Eski sohbet bağlamı yeni client-cache kapsamıyla uyumlu değilse yeni sohbet istenir.

Önizleme client ve service usage bağlamını audit kaydına yazar. Onaya gönderme ve onay sırasında bu bağlam, cache sürümü ve süre yeniden doğrulanır. Onay sadece seçili cache ID'sini günceller; created_at ve TTL yeniden başlamaz. Audit tablosunun bu metadata alanları silinebilen cache'e FK ile bağlanmaz.

Bu veri ayrımı, kullanıcıya token üzerinden client yetkisi atama aşamasından ayrıdır. Mevcut RPT işlem izinleri geçerlidir; token bazlı kullanıcı-client kısıtlaması henüz eklenmemiştir.

## Şema ve açık veri temizliği

V17 yalnızca `cache_change.service_usage_id`, `client_code` alanlarını ve sorgu indekslerini ekler. Eski migration dosyaları değiştirilmez. Uygulama başlangıcında cache/log temizliği yapılmaz.

Bu geçişte kullanıcının onayıyla eski paylaşılan veriler taşınmadan silinir. Yazıcılar durdurulup `scripts/clear-cache-logs.sql` çalıştırılır. Script:

- Tanım, sohbet ve geçmiş karar kayıtlarını korur.
- Bekleyen cache içerik taleplerini STALE yapar.
- Önce request_log, sonra response_cache kayıtlarını tek transaction içinde siler.
- Identity sayaçlarını sıfırlamaz; eski audit kimlikleri yeni kayıtlara bağlanmaz.

## Test verileri

GIB/MERSIS `seedTestData` komutları aynı şekilde kullanılır. Script aynı usage/key çifti için aynı ID, farklı usage/key çifti için farklı ID bekler. Boş cache, başarılı mock yanıtları ve her client için 100 anahtar üreten şablonlarla üç client için servis başına 300 cache kaydı beklenir.
