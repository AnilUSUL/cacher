# Basit yerel MSSQL kurulumu

Bu ayarlar yalnızca yerel geliştirme içindir. SQL Server 2022 Developer kullanılır. Apple Silicon’da Docker Desktop → Settings → General altında **Apple Virtualization framework** ve **Rosetta** açık olmalıdır; imaj `linux/amd64` mimarisindedir.

## Başlatma

Proje klasöründe iki komut yeterli:

```bash
./scripts/db-up.sh
./scripts/run-local.sh
```

İlk komut SQL Server’ı başlatır, hazır olmasını bekler ve yoksa `cacher` veritabanını oluşturur. İkinci komut Spring Boot’u çalıştırır; JDK 25 gerekir. Flyway, `src/main/resources/db/migration/` altındaki migration’ları sırayla uygular. V1 temel beş tabloyu oluşturur; sonraki migration’lar şemayı yükseltir. V10 dış sistem, cache tanımı ve pattern tablolarını ilişkileriyle ekler. Sonraki açılışlarda uygulanmış migration tekrar çalıştırılmaz.

V10 mevcut verileri silmez. Dolu `external_service.external_system_id` değerleri, aynı ID ile oluşturulan `external_system` kayıtlarına bağlanır. Bu kayıtların bilinmeyen kod/isim/açıklama bilgileri boş kalır; sonradan tamamlanabilir. Güncellemeyi almak için backend’i yeniden başlatmak yeterlidir; veritabanını veya volume’ü yeniden oluşturmayın.

## Bağlantı bilgileri

| Ayar | Değer |
|---|---|
| Sunucu | `localhost:1433` |
| Veritabanı | `cacher` |
| Kullanıcı | `sa` |
| Parola | `Cacher123!` |

Parola `compose.yml` ve `application.yml` içinde sabittir. `.env`, ayrı kullanıcı, init imajı veya Spring profili gerekmez. Mevcut eski `.env` artık bu kurulumda kullanılmaz. Parolayı değiştirirken iki dosyayı ve mevcut SQL Server login parolasını birlikte güncelleyin; Compose ortam değişkeni kalıcı veritabanındaki parolayı değiştirmez.

SQL Server yalnızca `127.0.0.1:1433` üzerinden erişilebilir. Sabit `sa` parolası ve `trustServerCertificate=true` sadece yerel geliştirme içindir.

## Dosyaların görevi

- `compose.yml`: tek SQL Server servisi, kalıcı volume ve sağlık kontrolü.
- `scripts/db-up.sh`: SQL Server’ı ve `cacher` veritabanını hazırlar.
- `scripts/run-local.sh`: `./gradlew bootRun` çalıştırır.
- `application.yml`: sabit JDBC bilgileri; Flyway açık, Hibernate validate.
- `db/migration/V1__create_schema.sql`: temel beş uygulama tablosu.
- `db/migration/V10__cache_definition_tables.sql`: `external_system`, `cache_definition`, `request_key_pattern`, `response_key_pattern`, `response_item_path_value` tabloları ve FK ilişkileri.
- `db/migration/V11__literal_pattern_cache_keys.sql`: pattern anahtarlarının `değer1|değer2` olarak tutulması için Unicode uzun anahtar alanı.
- `db/migration/V12__remove_cache_key_format.sql`: artık kullanılmayan `key_format` alanını kaldırır; veri temizliği yapmaz.

## Durdurma / tekrar başlatma

```bash
docker compose stop
./scripts/db-up.sh
```

Veriler `cacher_mssql_data` volume’unda kalır. `docker compose down -v` verileri siler; normal durdurmada kullanmayın.

## Kontrol

```bash
docker compose ps
docker compose logs --tail=50 mssql
```

Host klasörü bağlanmadığı için önceki `Documents / operation not permitted` bind mount sorunu oluşmaz. Microsoft’un yerel ARM64 SQL Server imajı yoktur; Rosetta emülasyonu yerel geliştirme içindir. [Microsoft container desteği](https://learn.microsoft.com/en-us/sql/linux/quickstart-install-connect-docker).
