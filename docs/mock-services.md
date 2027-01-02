# WireMock ile yerel GİB ve MERSİS mock servisleri

Mock sunucusu Java tabanlı WireMock 3.13.2 ile Docker içinde çalışır. Python kurulumu veya özel sunucu kodu gerekmez.

```bash
docker compose up -d --build --wait mock-services
./scripts/seed-data.sh
```

Seed adımı için MSSQL ve uygulama tabloları hazır olmalıdır (ilk kurulumda önce `scripts/db-up.sh` ve `scripts/run-local.sh`). Seed üç istemciyi ve iki servisi ekler; eski `.invalid` adreslerini mock URL’lerine geçirir. Daha önce kendiniz yapılandırdığınız URL’leri değiştirmez.

| external_service.code | external_service.url | Metot |
|---|---|---|
| GIB | `http://localhost:9090/gib/query` | POST |
| MERSIS | `http://localhost:9090/mersis/query` | POST |

Bu adresler Spring Boot’un bilgisayarda çalıştığı kurulum içindir. Uygulamayı aynı Compose ağına taşırsanız `localhost` yerine `mock-services` kullanın.

Doğrudan mock çağrısı:

```bash
curl http://localhost:9090/gib/query \
  -H 'Content-Type: application/json' -d '{"vkn":"1234567890"}'
curl http://localhost:9090/mersis/query \
  -H 'Content-Type: application/json' -d '{"kullaniciAdi":"Ali","kullaniciAdiSoyadi":"Veli","detayReferansNo":"202603041234"}'
```

Yanıtta `serviceCode`, `mock: true`, `success: true`, örnek şirket bilgisi `result` bulunur. GİB ayrıca gövdeyi `request` alanında döndürür; MERSIS istek alanlarını doğrudan `result` içinde döndürür. Önceki Python mock’una ait `reference` alanı kaldırılmıştır. GİB gelen gövdeyi yansıtır; MERSIS aşağıda açıklanan üç alanı sabit sırayla döndürür. Bunlar resmi GİB/MERSİS sözleşmeleri değildir; cache akışını denemek için örnek JSON yanıtlarıdır. Geçersiz JSON 400, bilinmeyen endpoint 404 döner. GİB için nesne veya dizi JSON; MERSIS için aşağıdaki üç alanlı nesneyi gönderin.

Uygulama üzerinden client bazlı cache denemesi:

```bash
curl -i http://localhost:8080/api/v1/service-calls/ERP/GIB \
  -H 'Content-Type: application/json' -d '{"vkn":"1234567890"}'
curl -i http://localhost:8080/api/v1/service-calls/CRM/GIB \
  -H 'Content-Type: application/json' -d '{"vkn":"1234567890"}'
curl -i http://localhost:8080/api/v1/service-calls/CRM/GIB \
  -H 'Content-Type: application/json' -d '{"vkn":"9876543210"}'
```

Yeni body için sırasıyla `X-Cache: MISS`, `MISS`, `MISS` beklenir. Önceden cache’e alınmış body ilk çağrıda da HIT dönebilir. Gelen dış çağrıları `docker compose logs mock-services` ile görebilirsiniz; HIT için mock’a POST ulaşmaz.

Sağlık kontrolü: `curl http://localhost:9090/health`. Durdurma: `docker compose stop mock-services`.

## Tanım değiştirme ve ekleme

- `mock-services/mappings/gib.json` ve `mersis.json`: istek metodu, URL, eşleşme koşulları ve HTTP durum kodu.
- `mock-services/__files/gib-response.json` ve `mersis-response.json`: okunabilir yanıt şablonları. GİB şablonu `{{{request.body}}}` ile gövdeyi yansıtır; MERSIS `parseJson`/`toJson` ile alanları güvenli JSON olarak sabit sırada yazar.
- `mappings/health.json`: sağlık kontrolü; `mappings/invalid-json.json`: eşleşmeyen gövdelere 400 yanıtı.

Yeni servis için bir mapping ve yanıt dosyasını kopyalayıp `urlPath`, `bodyFileName` ve `serviceCode` değerlerini değiştirin. Ardından tanımları yeniden yükleyin:

```bash
docker compose up -d --build --wait mock-services
```

Gecikme denemesi için mapping içindeki `response` nesnesine `"fixedDelayMilliseconds": 25000`, HTTP hata denemesi için `"status": 500` ekleyebilirsiniz. Proxy’den denerken daha önce cache’e alınmamış bir body kullanın; HIT olursa mock çağrılmaz. Önceki mock yanıtları da cache süresi dolana kadar dönebilir.

Yüklü tanımlar: `http://localhost:9090/__admin/mappings`. Gelen çağrılar: `http://localhost:9090/__admin/requests`.

Dosyalar image içine kopyalanır; host dosya paylaşımı gerekmez. Yalnızca yerel geliştirme içindir. Kaynaklar: [WireMock Docker](https://wiremock.org/docs/standalone/docker/), [yanıt şablonları](https://wiremock.org/docs/response-templating/).

## MERSIS deterministik yanıt

MERSIS üç string alan bekler: `kullaniciAdi`, `kullaniciAdiSoyadi`, `detayReferansNo`. Ad soyad boş olabilir. Yanıtta bu alanlar sabit sırayla yazılır; aynı değerler, farklı boşluk veya alan sırasıyla gönderilse bile birebir aynı response body döner. Rastgele ID veya tarih üretilmez. Üç alandan herhangi biri değişirse yanıtın `result` bölümü değişir. `result` ayrıca `NACEBilgileri`, `sermayeBilgileri` ve `temsilciBilgileri` içerir. Ek request alanları mock yanıtına yansıtılmaz. Eksik alan veya string olmayan değer 400 döner.

Değişiklik sonrası `docker compose up -d --build --wait mock-services` çalıştırın. Uygulamadaki eski cache yanıtları bu işlemle değiştirilmez; doğrudan 9090 portundan mock çağırarak deneyebilirsiniz.
