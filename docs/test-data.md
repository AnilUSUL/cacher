# GIB ve MERSIS test verisi oluşturma

MSSQL, backend uygulaması ve mock servisler çalışırken proje kökünde ilgili komutu çalıştırın.
Seçilen servis için geçerli bir `service_usage` (Bayatlama) tanımı bulunan client’lar kullanılır. Script tanımı olmayan client’ları listeler ve atlar. Yerel testte servis URL’leri mock servislere yönelmelidir. [Pattern tanımları](cache-patterns.md).

## GIB

```bash
./gradlew seedTestData -PtestService=GIB
```

## MERSIS

```bash
./gradlew seedTestData -PtestService=MERSIS
```

Her komut, seçilen servise tanımlı client’ları kullanarak 100 farklı request gövdesiyle toplam 2.000 çağrı yapar. `request_log` ve `response_cache` kayıtlarını uygulama oluşturur. Cache key, ilgili client/servisin `request_key_pattern` tanımlarındaki alanların request değerleri arasına `|` konularak üretilir. Tam request gövdesinin hash'i kullanılmaz.

Örneğin GIB için `kimlikTipi + kimlikNo` ve `pattern_order=1` tanımı, `6|12300098706` anahtarını üretir. MERSIS için `kullaniciAdi + detayReferansNo` tanımı `Ali|202603041234` anahtarını üretir. `pattern_order=0` alanları isimlerine göre sıralar; birden fazla pattern varsa backend ile aynı sabit sıralama uygulanır.

Script ve backend aynı cache anahtarı üretim kodunu kullanır. İstek veya yanıt şablonu eksikse, üretilen request şablonla uyuşmuyorsa ya da başarılı yanıtın değerleri kabul koşullarını karşılamıyorsa yalnızca `request_log` oluşur. Bu çağrılar özette `LOG_ONLY` olarak sayılır ve sonuç CSV’sinde `responseCacheId` boş kalır. HTTP hatası, eksik request log veya beklenen bir cache kaydının oluşmaması komutu başarısız kılar. Script şablonları değiştirmez.

Cache kaydı oluşan çağrılarda `cache_key`, `service_usage_id`, servis ve `response_content` doğrulanır. Aynı kullanım ve anahtar aynı cache ID’sine bağlanır. Farklı client’lar aynı anahtarı üretseler de ayrı cache ID’leri kullanır. Şablon dışında kalan request alanları anahtarı etkilemez.

Mevcut kayıtlar script tarafından silinmez; geçerli cache kayıtları yeniden kullanılır. Çağrılardan önce cache için uygun `(service_usage_id, cache_key)` çiftlerinin sayısı, çağrılardan sonra doğrulanan cache ID sayısı yazdırılır. Boş cache, başarılı çağrılar, yeterli cache süresi ve 100 gövdeyi ayıran aynı pattern kurallarının tüm istemcilerde tanımlı olmasıyla servis başına 2.000 request log ve client sayısı × 100 cache kaydı beklenir; üç client için 300 cache kaydı oluşur. Çalışma sırasında pattern tanımlarını değiştirmeyin; süreleri koşuyu tamamlayacak uzunlukta tutun. Backend güncel kodla yeniden başlatılmış olmalıdır.
