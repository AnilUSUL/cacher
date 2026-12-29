# Response kuralları

Silme talebi satırdaki **Sil** butonuyla tek kayıt için hazırlanır; checker onayında silinir. Çoklu seçim kutuları ve toplu silme bulunmaz. Silme talebi gönderilirken kayıt bilgileri gösterilir; vazgeçilirse istek gönderilmez. Sonucu belirsiz bir silme isteği otomatik tekrarlanmaz; tekrar işlem yapmadan önce liste yenilenmelidir.

Tanım Ekranları → Cacheleme Kuralları → Response, `response_key_pattern → cache_definition → service_usage → client_system / external_service` ilişkilerinden Client Code, External Service Code ve Item Path bilgilerini listeler. `response_item_path_value.response_key_pattern` üzerinden bağlı tüm Item Path Value değerleri aynı satırdaki ayrı bir hücrede gösterilir.

İki kod filtresi bağımsız veya birlikte uygulanabilir. Seçenekler veritabanından gelir. Sayfalama değerleri değil kuralları sayar: sayfa başına 25 kural, ID azalan sıra.

## Ekleme ve düzenleme

Yeni kayıt boş tablo satırı açar. Client, servis ve Item Path seçilip/girilir. Değer ekle ile birden fazla değer alanı açılır; Kaldır ilgili değeri taslaktan çıkarır. Tüm değişiklikler satır sonundaki Onaya gönder ile tek talepte toplanır ve checker onayında tek transaction içinde uygulanır. Vazgeç taslağı iptal eder. Hatalarda taslak korunur, kaydedilmemiş değişikliklerde menü geçişi/çıkış/filtreleme/yenileme/sayfalama uyarısı gösterilir. Sekme kapatmada tarayıcının standart uyarısı kullanılır.

- Client–servis çiftinde Bayatlama zorunludur. Yoksa otomatik süre üretilmez; kullanıcıdan tanım oluşturması istenir. Birden fazla kullanım tanımı varsa 409 döner.
- Yeni kural mevcut cache tanımlarından ID’si en küçüğüne bağlanır; tanım yoksa oluşturulur. Düzenlemede aynı çiftin mevcut ilişkisi korunur; çift değişirse hedef kullanımın tanımına taşınır.
- Yeni kayıtta `pattern_order=1`, `check_item_path_value=1` kullanılır. Güncellemede bu alanlar korunur. Mevcut runtime değer kontrolünü ilişkili değer kayıtlarına göre yapar.
- Item Path `alan1 + alan2` ise her değer `değer1|değer2` biçimindedir. Alan ve değer sayıları eşleşmelidir. `pattern_order=0` olan kayıtlarda da giriş değerleri Item Path’in yazılış sırasına göre verilir; runtime eşleştirmede alanlarla birlikte sıralar.
- Birden fazla değer alternatiftir (OR); ayrı response kuralları birlikte sağlanmalıdır (AND).
- Değerlerin baştaki/sondaki boşlukları ve satır sonları aynen saklanır. Boş değer satırı `""` metnini eşleştirir. Hiç değer yoksa yalnızca alan varlığı kontrol edilir; iki durum farklıdır.
- Sadece değerler değiştiğinde de parent kuralın `version` bilgisi artırılır. Eski sürümle güncelleme/silme 409 döner. Değer satırları transaction içinde yeniden oluşturulur; parent ID sabit kalır.
- Silmeden önce kural ve ilişkili değerlerin kaldırılacağı açıklanır. Cache tanımı, request kuralları ve cache kayıtları silinmez.
- Bu ekran mevcut cache verilerini topluca temizlemez. Sonraki çağrılarda mevcut runtime, cache yanıtını güncel response kurallarıyla yeniden değerlendirir.

## Yetki ve API

Liste ve seçenekler `cache-records:read`; yazma işlemleri ayrıca `cache-records:update` gerektirir. Tanımlar doğrudan kaydedilmez; maker-checker talebi oluşturulur. Backend izin, sürüm, alan yolu ve değer sayısı kontrollerini uygular; proxy ile aynı dış servis → kullanım kilit sırasını izler.

`/api/v1/agent/response-patterns` altında Bearer RPT ile:

| Metot | Yol | İşlem |
|---|---|---|
| GET | `?clientId=1&externalServiceId=2&page=0` | Opsiyonel filtreler ve sayfalama |
| GET | `/options` | Client/servis seçenekleri |
| POST | boş | Ekleme talebi, 202 |
| PUT | `/{id}` | Güncelleme talebi, 202 |
| DELETE | `/{id}?version=0` | Kuralı ve bağlı değerlerini silme talebi, 202 |

```json
{
  "clientId": 1,
  "externalServiceId": 2,
  "itemPath": "islemSonucu + durum",
  "itemPathValues": ["BASARILI|AKTIF", "TAMAMLANDI|AKTIF"]
}
```

PUT gövdesine listeden gelen `version` eklenir. `itemPathValues` zorunlu bir dizidir; boş olabilir, null eleman içeremez. Geçersiz ifade veya değer sayısı 400 döner.

Yeni SQL migration gerekmez. Backend yeniden başlatılmalı; frontend bağımsız derlenir.

## Onay sonucu

POST/PUT/DELETE artık **202 Accepted** ve `{operationId, requestId, status, operationType}` döner. Hedef tablo onaydan önce değişmez. İsteğe bağlı `X-Operation-Id` UUID başlığı aynı talebin tekrar oluşturulmasını engeller; frontend yazma çağrılarında bu başlığı gönderir. Sonucu belirsiz istek otomatik tekrarlanmaz; Onaylar ekranından kontrol edilir. Maker `cache-records:read` + `update`, checker ayrıca `approve` veya `reject` izni kullanır. Kendi talebine karar verilemez. Onayda kayıt sürümü ve ilişkili tanımlar yeniden kontrol edilir; çakışma varsa işlem uygulanmaz. Ayrıntılar: [Maker-checker](maker-checker.md).
