# Cacher — GİB / MERSİS servis yanıt cache’i

Java 25, Spring Boot 4.1.1, Gradle 9.8.0, Hibernate/JPA ve Microsoft SQL Server kullanan katmanlı REST uygulaması. Temel beş tabloya, 28 Ekim 2026 tarihinde paylaşılan şemadaki dış sistem ve cache/pattern tanım tabloları eklenmiştir.

## Basit yerel kurulum

React arayüzü `frontend/` içinde bağımsız bir npm uygulamasıdır. Backend Gradle ile, frontend Node.js 24 ve npm ile ayrı derlenir/paketlenir. Backend JAR'ı frontend içermez; arayüz yapılandırılabilir backend adresine HTTP istekleri gönderir. [Bağımsız çalıştırma, paketleme ve giriş yönergeleri](frontend/README.md).

Apple Silicon’da Docker Desktop için Apple Virtualization framework + Rosetta açık olmalıdır. Proje klasöründe:

```bash
./scripts/db-up.sh       # MSSQL ve cacher veritabanı
./scripts/run-local.sh   # Spring Boot + Flyway tabloları (JDK 25)
```

Bağlantı: **localhost:1433 / cacher / sa / Cacher123!**

Kullanıcı adı ve parola `compose.yml` ve `src/main/resources/application.yml` içinde sabittir. MSSQL ve isteğe bağlı mock servisi aynı Compose dosyasındadır; tek `application.yml` kullanılır. `.env` veya profil seçimi gerekmez. Bu sabit yönetici hesabı yalnızca yerel geliştirme içindir.

Java tabanlı WireMock ile GİB/MERSİS çağrılarını yerelde denemek için `docker compose up -d --build --wait mock-services`, ardından `./scripts/seed-data.sh` çalıştırın. Mock URL’leri 9090 portundadır. [Mock servisler ve örnek istekler](docs/mock-services.md).

Flyway her başlangıçta kontrol yapar, yalnızca uygulanmamış migration’ları sırayla çalıştırır. `V1__create_schema.sql` temel beş tabloyu oluşturur; sonraki migration’lar mevcut şemayı yükseltir. `V10__cache_definition_tables.sql` beş tanım tablosunu ve ilişkilerini ekler. Önceki migration dosyaları checksum korunması için değiştirilmez. Hibernate `ddl-auto=validate` ile eşlemeyi kontrol eder. Migration’lar projenin yönettiği şema içindir; farklı bir harici şemaya doğrudan uygulanmamalıdır.

Detaylar: [Docker MSSQL rehberi](docs/docker-mssql.md). Test verilerini yüklemek için `./scripts/seed-data.sh` çalıştırın. [Test verileri ve örnek istekler](docs/test-data.md).

## Keycloak

Yerel Keycloak'ı kalıcı PostgreSQL veritabanıyla başlatmak için:

```bash
docker compose up -d --wait --wait-timeout 360 keycloak
```

Yönetim ekranı **http://localhost:8180/admin/**. Ayarlar named volume'de korunur; `down -v` volume'leri siler. İlk giriş bilgileri, yeniden başlatma ve kalıcılık açıklamaları: [Keycloak kurulumu](docs/keycloak.md).

## Entity’ler ve ilişkiler

| Entity / tablo | Alanlar |
|---|---|
| `ClientSystem` / `client_system` | id, version, code, description, name |
| `ExternalService` / `external_service` | id, version, code, description, name, url, external_system_id, service_type, soap_action |
| `ServiceUsage` / `service_usage` | id, version, request_content_logged, retention_interval_duration, client_system_id, external_service_id, effective_date, end_date, status, hour, connect_timeout, socket_timeout |
| `ResponseCache` / `response_cache` | id, created_at, version, cache_key, response_content, content_type, service_usage_id, status |
| `RequestLog` / `request_log` | id, query_date, version, client_system_code, external_service_code, query_result_date, query_result_type, request_content, response_cache_id, status, server_name, request_id, header_value |
| `ExternalSystem` / `external_system` | id, version, code, description, name |
| `CacheDefinition` / `cache_definition` | id, version, description, name, patterns_ordered, service_usage_id |
| `RequestKeyPattern` / `request_key_pattern` | id, version, item_path, pattern_order, request_key_pattern_item_type, request_key_pattern_region, xml_namespace, cache_definition_id |
| `ResponseKeyPattern` / `response_key_pattern` | id, version, item_path, pattern_order, cache_definition_id, check_item_path_value |
| `ResponseItemPathValue` / `response_item_path_value` | id, version, item_path_value, response_key_pattern |

```mermaid
erDiagram
    EXTERNAL_SYSTEM o|--o{ EXTERNAL_SERVICE : provides
    CLIENT_SYSTEM ||--o{ SERVICE_USAGE : configures
    EXTERNAL_SERVICE ||--o{ SERVICE_USAGE : configures
    SERVICE_USAGE ||--o{ RESPONSE_CACHE : caches
    RESPONSE_CACHE o|--o{ REQUEST_LOG : references
    SERVICE_USAGE ||--o{ CACHE_DEFINITION : defines
    CACHE_DEFINITION ||--o{ REQUEST_KEY_PATTERN : defines
    CACHE_DEFINITION ||--o{ RESPONSE_KEY_PATTERN : defines
    RESPONSE_KEY_PATTERN ||--o{ RESPONSE_ITEM_PATH_VALUE : contains
```

- `ServiceUsage.clientSystem` ve `.externalService`: lazy `ManyToOne`. Artık servis başına tek tanım yerine istemci/servis başına tanım kullanılır.
- `ResponseCache.serviceUsage`: lazy `ManyToOne`.
- `RequestLog.responseCache`: nullable lazy `ManyToOne`.
- `RequestLog` PK: **(id, query_date)**, `@IdClass(RequestLogId.class)` ile eşlenir.
- `client_system_code` ve `external_service_code` log anındaki metinler olarak tutulur; canlı tanımlara FK ilişkisi zorlanmaz.
- `ExternalService.externalSystem`: nullable lazy `ManyToOne`; `external_system_id` artık FK ile doğrulanır. `getExternalSystemId()` erişimi korunmuştur.
- `CacheDefinition.serviceUsage`, pattern tablolarının `.cacheDefinition` alanları ve `ResponseItemPathValue.responseKeyPattern`: zorunlu lazy `ManyToOne`. Son ilişkinin sütun adı görseldeki gibi `response_key_pattern` olarak korunur.
- Yeni tabloların her biri için repository bulunur. `pattern_order` satır sıralama numarası değildir; `item_path` içindeki sıranın kullanılıp kullanılmayacağını belirleyen 0/1 bayrağıdır. Cascade silme yoktur, entity’ler API’den doğrudan dönülmez.

Backend yeniden başlatıldığında V10 uygulanır. Önceden dolu olan `external_service.external_system_id` değerleri için aynı ID ile dış sistem tanımları oluşturulur; bilinmeyen kod, isim ve açıklama boş bırakılır ve daha sonra tamamlanabilir. Mevcut servis, cache ve log kayıtları korunur. Dolu dış sistem kodları benzersizdir.

Request pattern tanımlandığında cache key yalnızca seçilen request alanlarından üretilir. Response pattern alanları ve varsa izin verilen değer birleşimleri, hem dış servis yanıtında hem cache hit öncesinde kontrol edilir. [Pattern söz dizimi ve örnekler](docs/cache-patterns.md). Önceden kaldırılan `retention_cycle_period` geri eklenmez.

## Onaylanan tip varsayımları

Gerçek DDL sağlanmadığı için:

- ID: `Long` / SQL Server `BIGINT`, oluşturma stratejisi `IDENTITY` varsayılır. Log kimliği de sayısaldır.
- `version`: `long` / `BIGINT`, `@Version`, başlangıç 0.
- Zaman damgaları: `Instant` / `datetime2(6)` (UTC); `hour`: `LocalTime` / `time(6)`.
- `retention_interval_duration`: `Long`, **saniye**.
- `status`, `service_type`, `query_result_type`, `request_content_logged`, `connect_timeout`, `socket_timeout`: nullable `Integer`. Bilinmeyen kod değerleri enum’a çevrilmez.
- `pattern_order`: `Integer`; kullanılan her pattern için **0 veya 1** zorunludur. Null ve diğer değerler yapılandırma hatasıdır. `1` ifade sırasını korur; `0` alan adlarına göre sıralar.
- `patterns_ordered`, `request_key_pattern_item_type`, `request_key_pattern_region`, `check_item_path_value`: nullable `Integer`; bu alanlara henüz ek iş kuralları bağlanmaz. Response değer satırları tanımlanmışsa karşılaştırma yapılır; tanımlanmamışsa yalnızca alanların varlığı/tipi kontrol edilir.
- İçerik, açıklama ve header: Unicode `nvarchar(max)`; isim `nvarchar(200)`; kodlar `varchar(64)`. Diğer uzunluklar örnek SQL’de belirtilir.
- Pattern `item_path` ve `xml_namespace`: `nvarchar(2048)`; `item_path_value`: `nvarchar(max)`.

`request_content_logged`, status/kodlar, hour ve tablo timeout alanları bu değişiklikte **eşlenmiştir**; anlamları/birimleri verilmediği için bunlara yeni iş kuralları bağlanmamıştır. Mevcut geçerli istek gövdesi loglama ve `cacher.http` timeout ayarları sürer. `soap_action`/`service_type` alanlarının eklenmesi SOAP desteği sağlamaz. HTTP 200 ve cache hit sonucunda `response_cache_id` ve `query_result_date` doldurulur. `query_result_type`, `server_name`, `request_id` ve `header_value` alanları henüz doldurulmaz.

## Endpoint ve cache

`POST /api/v1/service-calls/{clientCode}/{serviceCode}`

```bash
curl -i http://localhost:8080/api/v1/service-calls/ERP/GIB \
  -H 'Content-Type: application/json' \
  -d '{"vkn":"1234567890"}'
```

Path içindeki kodlar istemci ve servisi seçer; JSON gövdesi ek bir `body` zarfı olmadan dış servise POST edilir; URL `external_service.url` üzerinden alınır. Response gövdesi ve `X-Cache: HIT/MISS` döner. Sağlayıcı kimlik doğrulaması, SOAP/WSDL ve GİB/MERSİS iş sonucu sözleşmeleri ayrıca uygulanmalıdır.

1. Validasyonu geçen JSON gövdesi `request_log.request_content` içine ayrı `REQUIRES_NEW` transaction ile yazılır. Bozuk JSON/validasyon hataları 400 döner ve loglanmaz. Dış çağrı başarısız olsa da log korunur.
2. İstemci kodu çözülür; önce dış servis kilitlenir, sonra istemci/servis çiftinin tarih aralığında geçerli `service_usage` kaydı kontrol edilip kilitlenir. Null başlangıç/bitiş sınırsızdır; bitiş tarihi dışlayıcıdır. Aynı çift için çakışan tarih aralıkları tanımlanmayın; birden fazla uygun kayıt veri erişim hatası üretir.
3. Cache kullanımı için ilgili `service_usage` → `cache_definition` altında hem request hem response pattern bulunmalıdır. Bunlardan biri yoksa mevcut cache okunmaz, dış servis çağrılır ve yanıt cache’e yazılmaz; tam-body/hash yöntemine geri dönülmez. İki tanım da varsa `item_path` alanlarının request değerleri `|` ile birleştirilir ve `cache_key` içine doğrudan yazılır: örneğin `6|12300098706`. Cache sorgusu `service_usage_id + cache_key` üzerinden yapılır. Aynı anahtar farklı client’larda aynı kalır; her kullanımın farklı `response_cache.id` kaydı vardır. Seçilen request alanı eksik/null/nesne/dizi ise veya `|` içeriyorsa yine cache işlemleri atlanır. Cache kullanılmayan çağrıların log bağlantısı boş kalır. V11 anahtarı `nvarchar(max)` olarak genişletir; V12 geçici `key_format` alanını kaldırır. Bu migration’lar başlangıçta veri temizliği yapmaz.
4. Son kullanma zamanı **`created_at + retention_interval_duration`** olarak hesaplanır. Süre 0/null/negatif ise eski yanıt yeniden kullanılmaz. TTL, cache kaydının bağlı olduğu son yazan kullanım tanımından okunur; hit yapan istemciye göre değişmez. Yanıt yenilenince kullanım bağlantısı son yazana güncellenir.
5. Kullanılabilir cache yoksa dış çağrı yapılır. İki pattern tanımı da bulunan ve request alanları uygun olan çağrılarda **HTTP 200** yanıtı, response pattern kurallarını sağlıyorsa içerik tipiyle birlikte cache’e yazılır. Response alanı eksik/geçersizse 502 döner; alanlar mevcut fakat değerler eşleşmiyorsa yanıt değiştirilmeden, cache’e yazılmadan döner. Cache devre dışıysa response pattern kontrolü uygulanmaz ve metin yanıtları da aynen aktarılır. Diğer başarılı 2xx yanıtlar cache’e yazılmadan aynen aktarılır. `response_content` ham metin gövdedir, metadata zarfı değildir. V3 migration’ı `content_type` sütununu ekler; eski kayıtlar JSON kabul edilir.
6. Cache’e yazılan HTTP 200 veya geçerli cache HIT için ilgili istek logunun `response_cache_id` alanı cache kaydına bağlanır; `query_result_date` doldurulur. Cache ve log güncellemesi aynı transaction içindedir. Güncelleme başarısız olursa ikisi de geri alınır, önceden ayrı transaction’da yazılan istek logu boş bağlantıyla korunur. Cache’e alınmayan yanıtlar ve bağlantı hatalarında ilişki boş kalır. Eski loglar geriye dönük tahminle eşleştirilmez. Scheduler cache’i sildiğinde log korunur ve FK null yapılır.

Kilit dış servis satırı başınadır; aynı servisi kullanan farklı istemcilerin ve farklı gövdelerin çağrıları da sıraya girer. Otomatik retry yoktur. Dış serviste başarılı işlemden sonra DB commit hatası/süreç kapanması halinde tekrar ücretlenme olasılığı vardır; kesin tek ücret garantisi sağlayıcının idempotency desteğini gerektirir. HTTP 200 içinde iş hatası dönen sağlayıcılar için cache öncesi sağlayıcıya özel başarı kontrolü eklenmelidir.

## Hatalar

| Durum | HTTP |
|---|---|
| Geçersiz istek | 400 |
| Tanımsız istemci veya geçerli servis kullanımı yok | 404 |
| Dış servis HTTP/ağ/DNS/TLS hatası | 502 |
| Dış servis timeout | 504 |
| Kesilme, DB/kilit/transaction hatası | 503 |

Yanıtlar `application/problem+json` formatındadır. DB erişimi yokken kontrolsüz ücretli çağrı yapılmaz. `clientCode` kimlik doğrulama kanıtı değildir; üretimde doğrulanmış istemciyle eşlenmelidir. Log/cache saklama süresi, gövde boyut sınırı ve hassas veri erişimini dağıtım ortamında yapılandırın.

## Yapı ve testler

`src/main/java/com/example/cacher` altında `controller`, `dto`, `service`, `repository`, `entity`, `client`, `config`, `exception` katmanları bulunur.

```bash
./gradlew test             # Birim + H2 uygulama entegrasyon testleri
./gradlew integrationTest  # Docker üzerinde gerçek MSSQL; ayrı opt-in task
./gradlew bootJar
```

Testcontainers geçici SQL Server geliştirici sürümü lisansını kabul eder. MSSQL suite’i tüm migration’ları sırasıyla çalıştırır; V9’dan V10’a geçişte eski dış sistem ID’lerinin, cache içeriğinin ve log bağlantılarının korunduğunu ayrıca doğrular.

Gradle varsayılan olarak Java 25 toolchain kullanır. Farklı bir kurulu JDK hedeflemek için `-PjavaVersion=<sürüm>` verilebilir.

28 Ekim 2026 doğrulaması: `test` kapsamında 154, gerçek SQL Server `integrationTest` kapsamında 69 test başarılı; `bootJar` başarılı. Bayatlama yönetimi CRUD, filtreler, yetki/sürüm kontrolleri ve ilişkili kayıtların korunması dahil backend kontrolleri geçti. Frontend’de 178 test ve bağımsız derleme başarılı.

## Bayatlama tanımlarını yönetme

Tanım Ekranları → Bayatlama üzerinden kullanım tanımları listelenir, Client/External Service ile filtrelenir ve yetkiye göre eklenir, düzenlenir veya silinir. [Alanlar, API ve ilişki kuralları](docs/staleness-management.md).

## Wizard

Client → Dış Servis → Bayatlama → İstek Şablonu → Yanıt Şablonu → Özet ve Onaya Gönder akışında Client ve Dış Servis için mevcut tanımı seçin veya Yeni tanım seçeneğiyle kayıt hazırlayın. Bayatlama, İstek Şablonu ve Yanıt Şablonu adımlarında mevcut tanımları seçebilir, ekleme ve güncelleme taslakları hazırlayabilirsiniz; son adımda eski/yeni değerler gösterilir. Seçilen Client/servis için tek Request ve tek Yanıt şablonu kullanılabilir. Yeni şablon yalnızca tanım yoksa hazırlanır. İstek ve Yanıt adımlarının her birinde bir şablon seçilmesi zorunludur. Wizard üzerinden kayıt kaldırma veya silme işlemi yapılmaz. Son adım tek bir onay talebi oluşturur; farklı bir checker onayladığında tüm işlemler ilişkileriyle birlikte tek transaction içinde uygulanır. [Kullanım, yetkiler ve API](docs/cache-wizard.md).

## Otomatik cache temizliği

Süresi dolan `response_cache` kayıtları varsayılan olarak 30 günde bir, 500’lük partilerle silinir. İstek logları korunur, cache FK alanları null yapılır. İstek ve temizleme aynı dış servis kilidini, ardından kullanım kilidini alır. Ayarlar ve işlem ayrıntıları: [Cache temizliği](docs/cache-cleanup.md).

## Doğal dille cache düzenleme

Backend agent API’si Keycloak Bearer RPT kullanır. Tüm kayıtlı servisler için ortak `cache-records` read/update/approve/reject izinleri uygulanır. Maker yeni JSON'u önizleyip onaya gönderir. Farklı bir checker onayladığında yalnızca ilgili client’ın cache kaydı güncellenir; mevcut TTL korunur. V8 migration’ı `cache_change` tablosuna talep ve karar alanlarını ekler; geçmiş kayıtları korur.

Frontend ortak izinler ve maker-checker API’sine uyarlanmıştır. Maker “Onaya gönder”, checker “Onaylar” ekranını kullanır. Eski doğrudan confirm endpoint’i 410 döner. [Güncel izinler, API örnekleri ve geçiş rehberi](docs/maker-checker.md). Model bağlantısı ve başlatma bilgileri: [Cache agent rehberi](docs/cache-agent.md).


Backend RPT kabul testleri (Docker gerekir):

```bash
./gradlew test bootJar integrationTest keycloakIntegrationTest
```

Keycloak testleri ayrı ve geçici bir realm kullanır; mevcut yerel Keycloak veya MSSQL verilerini değiştirmez. Güncel akış ve test kapsamı: [Maker-checker rehberi](docs/maker-checker.md).

## Client bazlı cache ayrımı

V17 yalnızca onay talebinin client/kullanım bağlamını ve sorgu indekslerini ekler; cache/log verilerini otomatik silmez. Cache ve log temizliği gerektiğinde yazıcılar durdurularak `scripts/clear-cache-logs.sql` ayrıca çalıştırılır. Identity sayaçları sıfırlanmaz; audit kayıtları korunur, bekleyen cache içerik talepleri STALE yapılır.

Arama: `POST /api/v1/agent/cache/search` gövdesi `clientCode`, `serviceCode`, `requestContent` içerir. `GET /api/v1/agent/client-codes` client listesini döndürür. Token üzerinden kullanıcı-client kısıtlaması bu veri ayrımından ayrı bir yetkilendirme aşamasıdır.
