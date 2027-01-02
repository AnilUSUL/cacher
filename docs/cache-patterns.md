# Request ve response pattern kuralları

Kurallar, çağrıda seçilen `service_usage` → `cache_definition` üzerinden yüklenir. V11 migration `cache_key` sütununu Unicode uzun metin saklayacak şekilde genişletir. V12, geçici `key_format` alanını kaldırır; güncel şemada bu alan kullanılmaz. Mevcut tanım verilerine otomatik pattern eklenmez.

## Request: cache key için alan seçimi

Örnek `request_key_pattern`:

| Alan | Değer |
|---|---|
| item_path | `kimlikTipi + kimlikNo` |
| pattern_order | `1` |
| cache_definition_id | İlgili kullanımın cache tanımının ID’si |

Request:

```json
{"kimlikTipi":6,"kimlikNo":"12300098706","kullaniciKodu":"222"}
```

Veritabanındaki `response_cache.cache_key` değeri doğrudan **`6|12300098706`** olur. `kullaniciKodu` bu tanımda anahtarı etkilemez. `kimlikTipi` veya `kimlikNo` değiştiğinde anahtar değişir.

Pattern anahtarına hash, alan adı veya servis bilgisi eklenmez; yalnızca request değerleri `|` ile birleştirilir. Sayı ve boolean değerleri JSON metin karşılıklarıyla, string değerleri içerikleriyle kullanılır; örneğin `6` ve `"6"` aynı seçili değeri temsil eder. Büyük/küçük harfler ve boşluklar korunur. Tek bir değerin içinde `|` varsa belirsiz birleşimler oluşmaması için bu çağrı cache kullanılmadan dış servise iletilir.

Cache sorgusu **dış servis + cache_key** üzerinden yapılır. Dış servis `service_usage` ilişkisi üzerinden bulunur; client anahtarın parçası değildir. Bu nedenle GIB ve MERSIS aynı `cache_key` değerini birbirinden bağımsız kullanabilir. `cache_key` üzerindeki eski global unique constraint kaldırılmıştır; uygulamanın dış servis satır kilidi aynı servisteki eşzamanlı cache oluşturma işlemlerini sıraya alır. Doğrudan SQL yazan araçlar bu kilit akışını kullanmalıdır.

- `pattern_order=1`: `item_path` içindeki sıra korunur. Örnekte `kimlikTipi+kimlikNo` → `6|12300098706`, `kimlikNo+kimlikTipi` → `12300098706|6` olur.
- `pattern_order=0`: alan adları sabit alfabetik sıraya alınır. Bu iki ifade aynı anahtarı oluşturur; alan/değer eşleşmesi korunur.
- JSON body içindeki property sırası, her iki durumda da sonucu değiştirmez.
- Alanların etrafındaki boşluklar temizlenir. `$.kimlikNo` ve `kimlikNo` eşdeğerdir. `sorgu.kimlikNo` gibi nesne yolları desteklenir.
- Alan değeri string, sayı veya boolean olmalıdır. Eksik/null alanlar, nesneler ve diziler uygun değildir. Dizi indeksleri, wildcard ve genel JSONPath ifadeleri desteklenmez.

Eksik `kimlikNo` veya seçilen alanlarda null/nesne/dizi değerleri varsa cache okuma ve yazma atlanır. Request dış servise gönderilir; yanıt mevcut dış servis hata işleme kurallarıyla kullanıcıya iletilir. Bu yolda response cache pattern kontrolü de uygulanmaz. Request log saklanır; `response_cache_id` boş kalır. Aynı uygunsuz request tekrar gelirse yine dış servis çağrılır; tam-body anahtarına geri dönülmez. Mevcut cache kayıtları değiştirilmez.

Cache kullanımı için ilgili `service_usage` → `cache_definition` altında **hem request hem response pattern kaydı** bulunmalıdır. Request veya response pattern yoksa, yalnızca boş bir cache tanımı varsa ya da cache tanımı hiç yoksa cache tamamen atlanır. Mevcut cache bulunsa bile okunmaz; dış servisin yanıtı cache’e yazılmadan döner ve logun `response_cache_id` alanı boş kalır. Başka bir istemcinin kullanımında bulunan pattern’ler bu kullanım için yeterli değildir. Tam-body SHA-256 anahtarına geri dönüş yapılmaz.

Aynı dış servis için istemcilerde tutarlı anahtar kuralları kullanılmalıdır. Servisin anahtar yöntemini değiştirirken eski cache kayıtları temizlenmelidir. Veri temizliği bir defalık işletim işlemidir; V12 migration’ına veya uygulama başlangıcına otomatik silme eklenmemiştir. ID sayaçları sıfırlanmaz; geçmiş onay taleplerinin yeni cache kayıtlarıyla yanlış eşleşmesi önlenir.

## Response: alan ve değer kontrolü

Örnek `response_key_pattern`:

| Alan | Değer |
|---|---|
| item_path | `islemSonucu + kod` |
| pattern_order | `1` |
| cache_definition_id | İlgili cache tanımının ID’si |

Bu pattern’e bağlı `response_item_path_value` satırında:

```text
item_path_value = BAŞARILI|00
response_key_pattern = ilgili response_key_pattern.id
```

Şu yanıt eşleşir:

```json
{"islemSonucu":"BAŞARILI","kod":"00","aciklama":"Tamamlandı"}
```

`+`, response alanlarını birleştirir; `|`, beklenen değerleri ayırır. Değerler her zaman **yazılan item_path sırasıyla** girilir. Örneğin `kod+islemSonucu` için `00|BAŞARILI` yazılmalıdır. `pattern_order=0` iken sıralama yapılırken alanlar ve onlara bağlı beklenen değerler birlikte taşınır; farklı alanların değerleri birbirinin yerine geçemez.

Karşılaştırma tam ve büyük/küçük harfe duyarlıdır; değerlerdeki boşluklar korunur. Ayırıcı olarak kullanıldığından beklenen tek bir değerin içinde literal `|` desteklenmez. Bir pattern için birden fazla değer satırı varsa bunlar alternatiflerdir; örneğin `BAŞARILI|00` veya `TAMAM|01`. Birden fazla response pattern varsa hepsi sağlanmalıdır. Hiç değer satırı yoksa yalnızca alanların mevcut ve uygun tipte olması kontrol edilir.

| Durum | Davranış |
|---|---|
| Request veya response pattern kaydı yok | Mevcut cache okunmaz, dış servis çağrılır; yanıt cache’e yazılmaz. |
| Request pattern alanı eksik/null/nesne/dizi | Cache ve response pattern kontrolleri atlanır; dış servis çağrılır, yanıt cache’e yazılmadan döner. |
| HTTP 200, alanlar ve tanımlı değerler eşleşiyor | Yanıt cache’e yazılır, log cache kaydına bağlanır. |
| Alanlar mevcut, değer birleşimi eşleşmiyor | Yanıt aynen döner; cache yazılmaz, yeni logun cache bağlantısı boş kalır. |
| JSON geçersiz veya gerekli alan eksik/null/nesne/dizi | HTTP 502, `RESPONSE_PATTERN_MISMATCH`; cache yazılmaz. |
| Pattern tanımı hatalı | Dış çağrıdan önce HTTP 500, `CACHE_PATTERN_CONFIGURATION_ERROR`. |

HTTP 200 dışındaki yanıtların mevcut işlenişi değişmez. Her iki pattern tanımı bulunduğunda süresi geçerli cache kayıtları da güncel response kurallarına göre kontrol edilir; uygun değilse dış servis çağrılır. Başarısız/eşleşmeyen yenileme eski cache içeriğini, sürümünü ve oluşturulma zamanını değiştirmez, yeni logu eski cache’e bağlamaz. Tanımların kaldırılması eski cache kayıtlarını silmez; yalnızca bu kullanım üzerinden okunmalarını ve yenilenmelerini engeller.

## Birden fazla tanım ve client bazlı cache

Bir kullanımın tüm cache tanımlarındaki request alanları anahtara katılır; tüm response pattern’leri kontrol edilir. Birden fazla request pattern ifadesi varsa ifadeler etkin alan yollarına göre sabit sıralanır; eşdeğer ifadeler bir kez kullanılır, her ifadenin kendi 0/1 kuralı korunur. Değerler tek bir `|` birleşiminde toplanır. Satır ID’leri, alan adları ve client kodu anahtara eklenmez. Aynı dış serviste aynı birleşimi üreten client’ların cache_key değerleri aynı olabilir. Kayıtlar service_usage_id ile ayrılır; farklı client’lar cache kaydı paylaşmaz.

`pattern_order` bir satır önceliği değildir. Null, 0/1 dışındaki değer, boş/geçersiz ifade, tekrar eden alan veya alan sayısıyla uyuşmayan değer sayısı yapılandırma hatasıdır. Eski tanımlarda sıra numarası olarak 2, 3 gibi değerler kullanılmışsa çalıştırmadan önce anlamına göre 0 veya 1 yapılmalıdır.

`patterns_ordered`, `check_item_path_value`, `request_key_pattern_item_type`, `request_key_pattern_region` ve `xml_namespace` için bu değişiklikte yeni anlam tanımlanmamıştır. Request/response kuralları yukarıdaki şekilde uygulanır.
