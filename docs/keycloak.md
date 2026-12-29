# Yerel Keycloak kurulumu

## Güncel backend izinleri

Backend artık yalnızca `cache-records` kaynağındaki `read`, `update`, `approve`, `reject` scope'larını kullanır. Tüm servisler ortak izinlerle yönetilir; bilinmeyen kaynaklar yetki sağlamaz. RPT içinde kaynak adları bulunmalıdır. Güncelleme talebi başka bir yetkili kullanıcı onaylayınca uygulanır.

**Güncel sözleşme: [Ortak izinler ve maker-checker](maker-checker.md).** Frontend de ortak izin/onay sözleşmesine geçirilmiştir; [kullanım rehberi](../frontend/README.md). Aşağıdaki eski RPT/frontend entegrasyon aşamaları tarihsel kayıttır; eski izin matrisi ve doğrudan confirm akışı artık backend için geçerli değildir. Compose kurulum ve kalıcılık adımları kullanılmaya devam eder.

Compose dosyasında Keycloak 26.8.1 ve yalnızca Keycloak için kullanılan PostgreSQL 17 bulunur. PostgreSQL host'a port açmaz. Keycloak yönetim ekranı yalnızca yerel makinedeki 8180 portuna yayınlanır. Resmi çok mimarili imajlar kullanılır; MSSQL'den farklı olarak amd64 platformu zorlanmaz.

## Başlatma

Proje kökünde:

```bash
docker compose up -d --wait --wait-timeout 360 keycloak
```

PostgreSQL bağımlılığı otomatik başlar. İlk çalıştırmada imajlar indirilir ve Keycloak şeması oluşturulur.

- Yönetim ekranı: **http://localhost:8180/admin/**
- İlk yönetici kullanıcı adı: **admin**
- İlk yönetici parolası: **KeycloakAdmin123!**

Bu sabit parolalar ve `start-dev` yalnızca yerel geliştirme içindir. İlk giriş hesabı bootstrap yönetici hesabıdır; kurulumu tamamladıktan sonra kalıcı bir yönetici hesabı oluşturabilirsiniz. Mevcut veritabanında yönetici parolasını Compose değişkenini değiştirerek sıfırlayamazsınız; hesabı Keycloak üzerinden yönetmelisiniz.

Hostname `http://localhost:8180` olarak sabittir; yönetim ve sonraki OIDC entegrasyonunda bu adresi kullanın.

## Ayarların kalıcılığı

Realm'ler, kullanıcılar, parolalar, roller, gruplar, client'lar ve yetki ayarları PostgreSQL'de tutulur. Veritabanı dosyaları `keycloak_postgres_data` named volume'üne yazılır; varsayılan Compose proje adıyla volume adı `cacher_keycloak_postgres_data` olur.

Keycloak'ı yeniden başlatmak için:

```bash
docker compose restart keycloak
```

İki servisi durdurup yeniden başlatmak için:

```bash
docker compose stop keycloak keycloak-db
docker compose up -d --wait --wait-timeout 360 keycloak
```

Normal `docker compose down` ve ardından `up` da volume'ü korur. Container yeniden oluşturulsa bile aynı volume ve aynı Compose proje adı kullanıldığı sürece ayarlar korunur. Başlangıçta realm sıfırlayan veya ayarları yeniden yükleyerek ezen bir script yoktur.

**`docker compose down -v` kullanmayın:** bu komut hem Keycloak hem MSSQL named volume'lerini siler. Docker Desktop üzerinden volume silmek veya veri temizliği yapmak da veri kaybına neden olabilir. Named volume yedek değildir; önemli ayarlar için ayrıca veritabanı yedeği alın.

## Durum kontrolü

```bash
docker compose ps keycloak keycloak-db
docker compose logs --tail=100 keycloak
```

**Önceki entegrasyonun tarihçesi:** Backend Bearer RPT geçişi tamamlandı. 1–3. aşamalar geçmiş uygulama adımlarını anlatır; güncel çalışma ve API sözleşmesi [4. aşamada](#backend-rpt-geçişi-4-aşama), son kontrol kapsamı [5. aşamadadır](#backend-rpt-geçişi-5-aşama).

## Backend RPT geçişi: 1. aşama

Resource Server bağımlılığı ve JWT ayarları eklendi. Varsayılan issuer `http://localhost:8180/realms/cacher`, audience `cacher-api` değeridir. Bunlar `CACHER_KEYCLOAK_ISSUER_URI` ve `CACHER_KEYCLOAK_AUDIENCE` ortam değişkenleriyle değiştirilebilir.

`RptAuthoritiesConverter`, doğrulanmış JWT içindeki `authorization.permissions` listesinden yalnızca şu eşleşmeleri kabul eder:

| Kaynak adı (`rsname`) | Scope | Backend authority |
| --- | --- | --- |
| `cache-records` | `read` | `PERM_CACHE_READ` |
| `cache-records` | `update` | `PERM_CACHE_UPDATE` |
| `cache-records` | `approve` | `PERM_CACHE_APPROVE` |
| `cache-records` | `reject` | `PERM_CACHE_REJECT` |

Kaynak UUID'si saklanmaz. RPT istenirken `response_include_resource_name=true` gönderilmelidir. Eksik/bozuk alanlar veya bilinmeyen eşleşmeler yetki üretmez; rollerden veya üst seviye `scope` claim'inden alternatif yetki alınmaz. Kaynak adları tam ve büyük/küçük harfe duyarlı eşleşir.

**1. aşamanın tamamlandığı andaki durum:** Converter henüz security filter chain'e bağlı değildi; HTTP Basic ve CSRF devam ediyordu. Bearer RPT 4. aşamada etkinleştirildi. Converter imza/issuer/audience/süre doğrulaması yapmaz; 4. aşamada JWT doğrulamasından sonra çalışacak şekilde bağlandı. Keycloak realm/client/policy tanımları ve frontend entegrasyonu ayrıca yapılmalıdır.

Converter testleri:

```bash
./gradlew test --tests com.example.cacher.RptAuthoritiesConverterTest
```

Resmi kaynaklar: [Keycloak container kurulumu](https://www.keycloak.org/server/containers), [veritabanı yapılandırması](https://www.keycloak.org/server/db).

## Backend RPT geçişi: 2. aşama

Sohbet geçmişi HttpSession'dan `agent_conversation` tablosuna taşındı. V5 migration uygulama başlangıcında bu yeni tabloyu ekler; önceki migration'lar değişmez. Mevcut session içindeki eski sohbetler otomatik taşınmaz; yeni conversation oluşturulur.

Sohbet oluşturmak için `POST /api/v1/agent/conversations`, mesaj için conversation ID içeren `POST /api/v1/agent/chat`, silmek için `DELETE /api/v1/agent/conversations/{id}` kullanılır. Ayrıntılar [sohbet API sözleşmesinde](cache-agent.md#sohbet-api-sözleşmesi).

Bu aşamada yalnızca backend değişti. Frontend'in conversation ID sözleşmesine uyarlanması gerekir. HTTP Basic ve CSRF devam eder. Cache işlem izinleri aşağıdaki 3. aşamada eklendi; Bearer RPT ile giriş 4. aşamada etkinleştirilecektir. Veritabanı sohbet sahibini, alanı, geçmişi, süreleri ve eşzamanlı işlem rezervasyonunu saklar; parola veya token saklamaz.

## Backend RPT geçişi: 3. aşama

İşlem izinleri servis katmanında uygulanır. Tüm kayıtlı servisler `cache-records` kaynağını kullanır. Güncel izin ve maker-checker sözleşmesi [ortak izinler rehberindedir](maker-checker.md).

- Sohbet, arama ve kayıt okuma için `read` gerekir.
- Önizleme ve talep gönderme için `read` + `update` gerekir.
- Onaylama için bunlara ek `approve`, reddetme için `reject` gerekir.
- Agent yalnızca `list_services` ve `find_cache` kullanır. Arama servis kodu ve tam request JSON ile yapılır.
- Kayıt ID'sini bilmek yetki sağlamaz. Her işlemde izin ve sahiplik yeniden kontrol edilir.

## Backend RPT geçişi: 4. aşama

Backend artık JWT Resource Server olarak çalışır. `/api/v1/agent/**` için HTTP Basic, yerel kullanıcı/parola, form login, HTTP session ve CSRF token akışı kaldırıldı. Her istekte `Authorization: Bearer <RPT>` gönderilir. Backend kullanıcı adına token almaz; token edinme, refresh ve Keycloak login işlemleri istemci tarafının sorumluluğudur. Backend'e Keycloak client secret eklenmedi.

### Yapılandırma ve doğrulama

```yaml
spring:
  security:
    oauth2:
      resourceserver:
        jwt:
          issuer-uri: ${CACHER_KEYCLOAK_ISSUER_URI:http://localhost:8180/realms/cacher}
          audiences:
            - ${CACHER_KEYCLOAK_AUDIENCE:cacher-api}
```

Kaynak UUID ayarı yoktur. Issuer, token içindeki `iss` ile tam eşleşmelidir; `localhost` ve `127.0.0.1` aynı issuer değildir. Keycloak, token audience listesine `cacher-api` eklemelidir. RPT istenirken `response_include_resource_name=true` kullanılır.

Spring Security, realm discovery/JWKS üzerinden imzayı ve issuer/audience/süreyi doğrular. Ek validator `sub` ve `exp` alanlarını zorunlu kılar; subject boş veya 255 karakterden uzun olamaz. Varsayılan zaman doğrulama toleransı 60 saniyedir. Anahtar keşfi ilk JWT isteğinde yapılır, anahtarlar cache'lenir. Her işlemde Keycloak'a izin sorgusu gönderilmez; izinler doğrulanmış token üzerinden okunur. Keycloak'ta izin değişikliği mevcut RPT'yi anında değiştirmez; yeni RPT veya mevcut token'ın süresinin dolması gerekir.

Geçerli ama izin içermeyen access token kimlik API'lerine erişebilir; izinli işlemlerde `403` alır. Realm/client rolleri veya üst seviye scope alanı işlem izni sağlamaz. Bu nedenle sıradan access token'ın RPT yerine kullanılabildiği varsayılmamalıdır.

### Kimlik ve izin API'leri

`GET /api/v1/agent/session` artık session oluşturmaz. Örnek yanıt:

```json
{
  "subject": "keycloak-user-id",
  "issuer": "http://localhost:8180/realms/cacher",
  "username": "anil",
  "expiresAt": "2026-10-25T15:03:00Z"
}
```

`username` yalnızca ekranda gösterilir; yoksa subject kullanılır. Yanıtta CSRF token/header, parola veya JWT bulunmaz.

`GET /api/v1/agent/permissions` örneği:

```json
{
  "pages": {"cacheOperations": true, "aiChat": true, "approvals": false},
  "operations": {"read": true, "update": false, "approve": false, "reject": false}
}
```

`pages` ilgili sayfa iznini, `operations.read` sayfa + okuma izinlerinin birlikte bulunduğunu, `operations.update` bunlara ek olarak güncelleme iznini gösterir. Frontend bu API ile sayfa ve buton görünürlüğünü belirleyebilir; backend her işlemde izinleri yeniden denetler.

### CORS, hata davranışı ve istemci sözleşmesi

- İzinli frontend origin'leri `CACHER_AGENT_ALLOWED_ORIGINS` ile belirlenir; varsayılan localhost/127.0.0.1 üzerindeki 5173 ve 4173 portlarıdır.
- Preflight için Authorization ve Content-Type header'ları, GET/POST/DELETE/OPTIONS metodları kabul edilir.
- Cookie ile kimlik doğrulama yoktur; `Access-Control-Allow-Credentials` gönderilmez. Frontend `credentials: 'omit'` kullanmalı, CSRF header göndermemelidir.
- Eksik/geçersiz/süresi dolmuş token: `401 UNAUTHORIZED` ve `WWW-Authenticate: Bearer`.
- Geçerli token, yetersiz izin: `403 ACCESS_DENIED`. Origin reddi CORS katmanında ayrıca 403 dönebilir.
- Basic header, eski JSESSIONID veya URL'deki access_token kimlik doğrulamaz.
- `/api/v1/service-calls/**` makineden makineye proxy sözleşmesi bu aşamada değiştirilmedi.
- `CACHER_AGENT_ENABLED=false` olduğunda agent API erişimi kapalıdır.

### Audit migration ve sahiplik

Yeni `V6__cache_change_actor_identity.sql` migration'ı normal backend başlangıcında Flyway tarafından uygulanır:
- `cache_change.actor` NVARCHAR(255) olur; yeni kayıtlarda JWT subject saklanır.
- `actor_issuer` VARCHAR(512) eklenir; yeni kayıtlarda doğrulanmış issuer saklanır.
- Eski audit kayıtlarının actor ve eski/yeni response içerikleri korunur; issuer'ı `local-basic` olarak işaretlenir. Eski bekleyen önizlemeler Keycloak kullanıcılarınca onaylanamaz; kayıt bulunup yeni önizleme hazırlanmalıdır.

Önizleme sahipliği issuer + subject ile ve büyük/küçük harfe duyarlı kontrol edilir. Aynı görünen kullanıcı adı veya aynı subject'e sahip başka issuer kayıt sahipliğini devralamaz. Sohbetlerde de issuer + subject kullanılır. Cache süresi, ortak istemci davranışı, sürüm kontrolü ve transaction kuralları korunur.

### Çalıştırma ve geçiş sınırı

Keycloak realm/client/izin tanımları ve MSSQL hazırken backend'i yeniden başlatın. `CACHER_AGENT_USERNAME` / `CACHER_AGENT_PASSWORD` artık kullanılmaz. `scripts/run-agent.sh` yalnızca model anahtarı ister; Keycloak ayarları yukarıdaki ortam değişkenleriyle verilebilir.

**Frontend geçişi devam ediyor.** PKCE giriş/çıkış ilk frontend adımında eklendi; Basic giriş formu kaldırıldı. RPT edinme/yenileme ve Bearer API istemcisi 2. frontend adımında, oturum/izin API entegrasyonu 3. frontend adımında eklendi. İzinli sayfalar gösterilir; conversation ID entegrasyonu 4. frontend adımında tamamlanarak kayıt arama/editör açıldı. Backend session endpoint'i login/refresh/logout işlemi yapmaz.

Doğrulama komutu:

```bash
./gradlew test bootJar integrationTest
```

HTTP testleri taklit decoder kullanmadan yerel bir OIDC discovery/JWKS sunucusunun imzaladığı JWT'lerle gerçek doğrulama zincirini çalıştırır. MSSQL testleri izole Testcontainers veritabanında eski V5 audit verilerini oluşturup V6 geçişinin içerikleri koruduğunu doğrular. Bunlara ek olarak gerçek Keycloak RPT testi 5. aşamada eklendi. Testler mevcut yerel realm/policy ayarlarını değiştirmez; izole test realm'i kullanır.

Kaynak: [Spring Security JWT Resource Server](https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html).


## Backend RPT geçişi: 5. aşama

25 Ekim 2026 son kontrol sonucu: **115 birim/HTTP/H2 testi, 41 MSSQL testi ve 3 gerçek Keycloak RPT testi başarılı; toplam 159 test.** Backend JAR paketi oluşturuldu ve frontend/test realm dosyalarını içermediği doğrulandı.

Backend doğrulaması üç ayrı test grubuna ayrılır:

| Komut | Ortam | Kontrol |
| --- | --- | --- |
| `./gradlew test` | Birim testleri, H2, yerel OIDC test sunucusu | JWT imza/issuer/audience/süre, sahiplik, izinler, CORS, Basic/cookie reddi, agent kapatma |
| `./gradlew integrationTest` | Geçici MSSQL container'ı | Migration, transaction, sürüm ve TTL koruması, audit sahipliği, ortak cache |
| `./gradlew keycloakIntegrationTest` | Geçici Keycloak 26.8.1 container'ı + H2 backend | Gerçek RPT üretimi ve HTTP üzerinden okuma/önizleme/kaydetme yetkileri |

Tüm backend doğrulaması ve paketleme:

```bash
./gradlew test bootJar integrationTest keycloakIntegrationTest
```

JDK 25 ve çalışan Docker gerekir. Normal `test` görevi container testlerini çalıştırmaz; MSSQL ve Keycloak testleri ayrı görevlerdir. Testlerin hiçbirinde yerel uygulama veritabanına test kaydı eklenmez, mevcut realm değiştirilmez veya ücretli LLM/dış servis çağrısı yapılmaz. Testcontainers kaynakları test sonunda kaldırır.

### Gerçek RPT kabul senaryoları

`KeycloakRptIntegrationTest`, `src/test/resources/keycloak/cacher-rpt-test-realm.json` fixture'ını yalnızca geçici container'a yükler. Test realm'inde cache okuyucu, maker, checker ve izinsiz kullanıcı vardır.

- Her alanın okuyucusu yalnızca kendi kayıtlarını okuyabilir; başka alandaki ID ile erişim 403 döner.
- Okuyucu önizleme oluşturamaz. Editör önizleme oluşturup kaydedebilir.
- Aynı editör için yalnızca sayfa + okuma izinleri istenerek daha dar bir RPT alınır. Bu token, önceden oluşturulan önizlemeyi onaylayamaz (403); içerik değişmez.
- Güncelleme izni içeren RPT ile kayıt güncellenir; sürüm artar, oluşturulma zamanı ve TTL değişmez.
- Audit kaydında gerçek token issuer'ı ve subject'i bulunur.
- RPT kaynak adları olmadan alınırsa backend yetki üretmez. Hiçbir role sahip olmayan kullanıcı için Keycloak RPT izin isteğini reddeder.

Test fixture'ındaki parola grant'i, sabit test parolası ve client secret yalnızca izole otomasyon içindir. Bunlar uygulama ayarı veya frontend login örneği değildir. Gerçek frontend Authorization Code + PKCE kullanmalıdır; test realm'i mevcut `cacher` realm'ine import edilmemelidir.

RPT alma ve `response_include_resource_name` parametresi için resmi kaynak: [Keycloak Authorization Services](https://www.keycloak.org/docs/latest/authorization_services/index.html#_service_obtaining_permissions).

### Backend tamamlandığında frontend için belirlenen sözleşme

1. `cacher-web` ile Authorization Code + PKCE login.
2. Kullanıcı access token'ıyla `cacher-api` için RPT edinme; `response_include_resource_name=true` gönderme.
3. API isteklerinde RPT Bearer header ve `credentials: 'omit'`; eski Basic/CSRF akışını kaldırma.
4. `/session` ve `/permissions` yanıtlarına göre kimlik, sayfalar ve read/update işlemlerini gösterme.
5. Sohbet oluşturup `conversationId` ile mesaj gönderme; genel cache işlemlerini aynı sohbetten yürütme.
6. Token yenilenince izinleri tekrar okuma; 401 için yeniden kimlik doğrulama/yenileme, 403 için erişim reddi gösterme. RPT eskiyse güncel izinler için yeniden edinme gerekir.

Bu aşamada frontend kodu değiştirilmedi. Backend paketi frontend kaynaklarını, test realm'ini veya test kullanıcılarını içermez. Maker–checker 2. faz kapsamındadır.


## Frontend — 1. adım: Keycloak giriş/çıkış

`keycloak-js` 26.2.4 ile `cacher-web` public client üzerinden Authorization Code + PKCE S256 girişi eklendi. Basic form kaldırıldı. Oturum kontrolü, kullanıcı adını gösterme, Keycloak çıkışı ve hata bilgi kutuları hazır. Token'lar adapter belleğinde kalır. Mevcut editör akışı `CacheWorkspace.jsx` içinde korunur; RPT/API geçişine kadar canlı uygulamadan çağrılmaz.

Kurulum, redirect/logout origin'leri ve Vite değişkenleri: [Frontend README](../frontend/README.md#keycloak-girişçıkış--1-adım).

Doğrulama: `npm test` ile 39 test başarılı; `npm run build` başarılı. Adapter davranışları test doubles ile doğrulanır. Tarayıcıda localhost:5173 giriş düğmesinden yerel Keycloak giriş ekranına yönlendirme, client_id=cacher-web, response_type=code ve code_challenge_method=S256 doğrulandı. Gerçek kullanıcıyla giriş dönüşü ve çıkış ayrıca kontrol edilmelidir. Sonraki adım RPT edinme ve API Bearer entegrasyonudur. Maker–checker kapsam dışındadır.


## Frontend — 2. adım: RPT ve Bearer API istemcisi

Keycloak giriş token'ıyla `cacher-api` için UMA RPT alınır; `response_include_resource_name=true` kullanılır. Kaynak UUID'si veya client secret tutulmaz. `VITE_KEYCLOAK_AUDIENCE` ile hedef audience değiştirilebilir (varsayılan `cacher-api`).

Access token yenileme ve RPT edinme eşzamanlı çağrılarda paylaşılır; RPT süresi dolmadan yenilenir ve sadece bellekte tutulur. Çıkış sırasında gelen eski yanıtlar reddedilir. API istemcisi cookie/Basic/CSRF kullanmaz; yalnızca RPT Bearer gönderir. 401 için GET en fazla bir kez tekrarlanır; yazma çağrıları ve 403 hataları otomatik tekrarlanmaz.

Giriş sonrası RPT edinme sonucu ekranda gösterilir; `/session` ve `/permissions` entegrasyonu 3. adım, conversation sözleşmesi 4. adımdır. Sohbet/editör bu adımda kullanıma açılmaz. Backend veya yerel Keycloak tanımları değiştirilmedi.

Ayrıntılı yaşam döngüsü ve test kapsamı: [Frontend RPT yönergesi](../frontend/README.md#rpt-ve-api-bağlantısı--2-adım).

2. frontend adımı doğrulaması: **65 frontend testi ve üretim derlemesi başarılı.** RPT/yenileme HTTP yanıtları otomatik testlerde taklit edilmiştir; bu adımda gerçek kullanıcıyla uçtan uca Keycloak/RPT/API doğrulaması yapılmadı.


## Frontend — 3. adım: Oturum, sayfa ve işlem izinleri

Frontend RPT ile `/session` ve `/permissions` çağırır. Backend'in doğruladığı kullanıcı adı gösterilir; cache ekranları etkin ortak izinlerle açılır. Okuma için sayfa + read, güncelleme için bunlara ek update gerekir. Sadece rol veya eksik/bozuk izin verisi erişim sağlamaz.

Salt okunur kayıt görünümünde yeni response, gerekçe, önizleme ve kaydetme kontrolleri yoktur. Alan dışı/kimliği bilinmeyen servis kayıtları gösterilmez. Güncelleme yetkisi kaldırılınca eldeki önizleme ve taslak bırakılır. RPT değiştiğinde izinler tekrar yüklenir; yükleme sırasında önceki izinlerle devam edilmez ve gecikmiş yanıtlar dikkate alınmaz.

Canlı uygulamada izinli sayfalar ve erişim türleri açıldı. Sohbet/kayıt arama bağlantısı 4. adımda `conversationId` sözleşmesine taşınacak. Backend, DB ve Keycloak ayarları bu adımda değiştirilmedi. Maker–checker kapsam dışıdır.

Doğrulama: **90 frontend testi + üretim derlemesi başarılı.** HTTP yanıtları testlerde taklit edildi; gerçek kullanıcıyla uçtan uca doğrulama yapılmadı. Ayrıntılar: [Frontend izin yönergesi](../frontend/README.md#sayfa-ve-işlem-izinleri--3-adım).


## Frontend — 4. adım: Conversation ID ve canlı çalışma alanı

İlk mesajda ortak OPERATIONS alanı için sohbet oluşturulur; sonraki mesajlar aynı `conversationId` ile gönderilir. “Yeni sohbet” mevcut sohbeti ID üzerinden siler, başarılı silmeden sonra yerel kayıt/taslak/önizlemeyi temizler. Eski ID'siz mesaj ve `DELETE /chat` çağrıları kaldırıldı.

İzinli alanların kayıt arama, salt okunur görüntüleme ve güncelleme akışı ana uygulamaya bağlandı. Alan değişiminde sohbet ve taslaklar ayrı ayrı korunur; geciken yanıt diğer alana taşınmaz. RPT yenilenirken içerik gizlenir, izinler değişmemişse mevcut sohbet ve taslak geri gelir. Yetki kaldırılması veya kullanıcı değişmesi eski çalışma durumunu temizler.

Backend hata kodları frontend'e taşınır. Süresi dolmuş/geçersiz/kayıp sohbet kullanıcı tarafından sıfırlanır; mesaj otomatik olarak yeni bir sohbete gönderilmez. Silme başarısızsa yerel durum korunur; zaten silinmiş sohbet için 404 yerel sıfırlamayı engellemez.

Doğrulama: **103 frontend testi ve üretim derlemesi başarılı.** API yanıtları taklit edilerek conversation/alan/yetki yaşam döngüsü ve kayıt güncelleme akışı doğrulandı. Gerçek kullanıcı/Keycloak/LLM/MSSQL ile uçtan uca test bu adımda yapılmadı. Backend, DB, Keycloak ve maker–checker kapsamı değiştirilmedi.

[Kullanım ve hata davranışları](../frontend/README.md#sohbet-ve-kayıt-akışı--4-adım).

## Frontend — 5. adım: Oturum ve hata deneyimi

Geçici token yenileme hataları (ağ/5xx/429) oturumu hemen kapatmaz; çalışma alanı bellekte korunur, izinler yeniden doğrulanana kadar gizlenir. Geçersiz oturumda yeniden giriş ve yerel taslağın kaybı açıkça bildirilir. İşlem API'sindeki 403 RPT/izinlerin yeniden alınmasını sağlar; reddedilen işlem otomatik tekrarlanmaz. Oturum/izin endpoint'lerinin 403 yanıtı yenileme döngüsü oluşturmaz. Etkin izin değişikliği bilgi kutusuyla gösterilir.

Kaydetme sonucu belirsizse mevcut önizleme ID'si korunur. Kullanıcı aynı onay isteğini yeniden deneyebilir; backend'in mevcut idempotent onay davranışı ikinci kez güncellemeyi engeller. Sürüm çakışmasında taslak ve gerekçe korunarak güncel kayıt yüklenir; süresi dolmuş önizlemede düzenleme adımına dönülür. Doğrulanmış kaydetme sonrası görünüm yenileme hatası ayrı bildirilir.

Doğrulama: **121 frontend testi ve üretim derlemesi başarılı.** HTTP yanıtları taklit edildi; gerçek kullanıcı/Keycloak/LLM/MSSQL ile uçtan uca test yapılmadı. Backend, DB ve Keycloak ayarları değiştirilmedi. [Ayrıntılı davranışlar](../frontend/README.md#oturum-ve-hata-deneyimi--5-adım).

## Frontend — 6. adım: Son doğrulama

Sonraki kapsamlı kontrolün sonuçları: [Uçtan uca doğrulama raporu](e2e-verification.md).

25 Ekim 2026: **123 frontend testi ve üretim derlemesi başarılı.** App, RPT yönetimi ve API istemcisinin birlikte çalıştığı iki ek test, işlem 403'ünde yazmayı tekrar etmeden izin yenilemeyi ve metadata 403'ünde yenileme döngüsünün engellenmesini doğrular. Otomatik frontend testleri taklit adapter/HTTP yanıtları kullanır.


Yerel MSSQL container'ı başlatıldı; mevcut V5/V6 migration'ları uygulanarak yerel şema V6'ya yükseltildi. Backend kontrol sırasında otomatik cache temizliği kapalı olacak şekilde çalıştırıldı; kalıcı ayarlar değiştirilmedi. [Sonuçlar ve canlı kabul adımları](../frontend/README.md#son-doğrulama--6-adım).

## İkinci Keycloak: yerel SAML test sağlayıcısı

Ana `compose.yml` içindeki `keycloak-idp`, gerçek AD FS yerine SAML akışını denemek içindir. Başlatma: `docker compose up -d --build keycloak-idp`. Yönetim ekranı: http://localhost:8380/mock-idp/admin/; yönetici: `admin` / `KeycloakAdmin123!`. Bunlar yalnızca yerel geliştirme parolalarıdır.

İlk açılışta `keycloak/idp-import/mock-adfs-realm.json` içe alınır. Realm: `mock-adfs`; test kullanıcısı: `testuser` / `Test123!`. Veriler `keycloak_idp_data` volume'ünde saklanır; mevcut realm varsa import dosyasındaki değişiklikler otomatik uygulanmaz.

Mevcut Keycloak'ta (http://localhost:8180) `cacher` realm'inde Identity providers → SAML v2.0 ekleyin; alias `mock-adfs` olsun. İkinci Keycloak'ın metadata adresi:

```text
http://localhost:8380/mock-idp/realms/mock-adfs/protocol/saml/descriptor
```

XML'i tarayıcıdan indirip dosya olarak içe aktarın; container içindeki `localhost` diğer container'a erişmez. Signature validation açık olsun; metadata'daki imzalama sertifikasını kullanın. Service Provider Entity ID `http://localhost:8180/realms/cacher`, NameID formatı `Unspecified`, yanıt binding'i POST olmalıdır. Test sağlayıcısındaki SAML client bu Entity ID ve `http://localhost:8180/realms/cacher/broker/mock-adfs/endpoint` dönüş adresiyle hazırdır.

Mevcut `cacher` realm'i ve uygulama yetkileri otomatik değiştirilmez. Giriş ekranında `mock-adfs` seçilerek test yapılır; yeni kullanıcıya uygulama rol/izinleri ayrıca atanır. Bu sağlayıcı Windows oturumu veya AD FS politikalarını taklit etmez.

Test realm dosyası imaj oluşturulurken kopyalanır; host klasörü bağlanmaz. Import dosyası değişirse `docker compose up -d --build keycloak-idp` çalıştırın. Mevcut realm otomatik güncellenmez.

Ana Keycloak ve test sağlayıcısını tarayıcıda `localhost` üzerinden açın. `127.0.0.1` ile `localhost` farklı siteler sayılır; Safari, HTTP akışında `SameSite=Lax` giriş çerezlerini bu siteler arasındaki SAML POST dönüşünde göndermez. İki sunucunun çerezleri farklı portlarla değil, test sağlayıcısının `/mock-idp` yoluyla ayrılır. Bu ayar yerel HTTP testi içindir; gerçek kurumsal sağlayıcı için HTTPS kullanın.

Eski yerel kurulumdan geçerken yalnızca `keycloak-idp` servisini yeni Compose ayarıyla yeniden oluşturun (`docker compose up -d --no-deps --wait keycloak-idp`). Kalıcı volume'ü silmeyin. Ana Keycloak'ta **Identity providers → mock-adfs** altında şu üç alanı güncelleyin:

| Alan | Değer |
|---|---|
| Identity Provider Entity ID | `http://localhost:8380/mock-idp/realms/mock-adfs` |
| Single Sign-On Service URL | `http://localhost:8380/mock-idp/realms/mock-adfs/protocol/saml` |
| Single Logout Service URL | `http://localhost:8380/mock-idp/realms/mock-adfs/protocol/saml` |

Sağlayıcı alias'ı, imzalama sertifikası, SP Entity ID ve `http://localhost:8180/realms/cacher/broker/mock-adfs/endpoint` dönüş adresi değişmez. Kaydettikten sonra girişe uygulamanın **Giriş Yap** düğmesinden yeniden başlayın.
