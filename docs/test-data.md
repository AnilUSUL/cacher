# GIB ve MERSIS test verisi oluşturma

MSSQL, backend uygulaması ve mock servisler çalışırken proje kökünde ilgili komutu çalıştırın.
Client, servis ve geçerli `service_usage` tanımları önceden bulunmalı; yerel test için servis URL'leri mock servislere yönelmelidir.
Cache verisi üretilecek her `service_usage` için ilişkili `cache_definition` altında hem `request_key_pattern` hem `response_key_pattern` tanımlanmalıdır. Biri eksikse çağrılar dış servise gider ve yalnızca request log oluşur; cache doğrulaması başarılı olmaz. Pattern alanları üretilen request ve mock response ile uyumlu olmalıdır. [Pattern tanımları](cache-patterns.md).

## GIB

```bash
./gradlew seedTestData -PtestService=GIB
```

## MERSIS

```bash
./gradlew seedTestData -PtestService=MERSIS
```

Her komut, seçilen servis için tüm kayıtlı client'ları kullanarak 100 farklı request gövdesiyle toplam 2.000 çağrı yapar. `request_log` ve `response_cache` kayıtlarını uygulama oluşturur. Cache key, ilgili client/servisin `request_key_pattern` tanımlarındaki alanların request değerleri arasına `|` konularak üretilir. Tam request gövdesinin hash'i kullanılmaz.

Örneğin GIB için `kimlikTipi + kimlikNo` ve `pattern_order=1` tanımı, `6|12300098706` anahtarını üretir. MERSIS için `kullaniciAdi + detayReferansNo` tanımı `Ali|202603041234` anahtarını üretir. `pattern_order=0` alanları isimlerine göre sıralar; birden fazla pattern varsa backend ile aynı sabit sıralama uygulanır.

Script ve backend aynı anahtar üretim kodunu kullanır. Script, çağrıları göndermeden önce her client için geçerli tek kullanım tanımını, pozitif cache süresini, request/response pattern varlığını ve tüm üretilen gövdelerin request pattern ile uyumunu kontrol eder. Eksik veya uyumsuz tanım varsa çağrılara başlamadan durur; tanımları kendisi değiştirmez. Bu kontrol cache verisi üretme amacına yöneliktir; normal proxy çağrılarının eksik request alanında cache kullanmadan dış servise gitme davranışı değişmez.

Her çağrıdan sonra veritabanındaki `cache_key`, servis ve `response_content` doğrulanır. Aynı servis ve aynı pattern anahtarını üreten farklı gövdeler veya client'lar aynı cache ID'sini paylaşabilir. Farklı anahtarların farklı ID'lere bağlandığı kontrol edilir. Pattern dışında kalan request alanları anahtarı etkilemez. Response kurallarını karşılamayan yanıtlar cache üretmediğinden script doğrulaması başarısız olur.

Mevcut kayıtlar script tarafından silinmez; geçerli cache kayıtları yeniden kullanılır. Beklenen cache sayısı tam gövde sayısına değil, tüm client'lar için hesaplanan farklı anahtar sayısına bağlıdır ve çağrılardan önce yazdırılır. Boş cache, başarılı çağrılar, yeterli cache süresi ve 100 gövdeyi ayıran aynı pattern kurallarının tüm istemcilerde tanımlı olmasıyla servis başına 2.000 request log ve 100 cache kaydı beklenir. Çalışma sırasında pattern tanımlarını değiştirmeyin; süreleri koşuyu tamamlayacak uzunlukta tutun. Backend güncel kodla yeniden başlatılmış olmalıdır.
