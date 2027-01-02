# Ortak izinler ve maker-checker backend sözleşmesi

Bu belge güncel backend davranışıdır. Tüm kayıtlı servisler ortak izinlerle yönetilir. Frontend de bu sözleşmeye geçirilmiştir: ortak izin JSON’u, onaya gönderme, talep listesi/detayı ve onay/red akışı kullanılır. Yeni frontend güncel backend ve V8 migration’ı ile birlikte çalıştırılmalıdır. [Ekranların kullanımı](../frontend/README.md).

## 1. Keycloak RPT

Backend, `cacher-api` audience ve yapılandırılmış issuer için imzası/süresi doğrulanan Bearer RPT kullanır. Yetki `authorization.permissions[].rsname` ve `scopes` alanlarından okunur; rol adı veya kaynak UUID'si uygulamada eşlenmez. RPT alınırken `response_include_resource_name=true` kullanılmalıdır.

Tek kaynak: `cache-records`. Scope'lar: `read`, `update`, `approve`, `reject`. Tanımlı kaynak ve scope çiftleri dışındaki değerler yetki sağlamaz. Bu izinler GIB, MERSIS ve sonradan tanımlanan tüm servislere uygulanır.

| İşlem | Gerekli izinler |
|---|---|
| Servisleri listeleme, kayıt bulma/görüntüleme, sohbet | read |
| Taslak hazırlama, onaya gönderme, kendi taleplerini görme | read + update |
| Başkalarının gönderilmiş taleplerini inceleme | read + update + (approve veya reject) |
| Onay | read + update + approve |
| Red | read + update + reject |

`cacher-web` istemcisinde Full Scope Allowed kapalıysa, dedicated client scope rol kapsamına `cacher-api` içindeki `cache-reader`, `cache-maker`, `cache-checker` rollerini ekleyin. Kullanıcı/grup rol ataması ile token rol kapsamı farklıdır: kullanıcıya atanmış rol kapsamda yoksa policy token üzerinden bu rolü göremez ve RPT isteği 403 alabilir. Varsayılan `roles` client scope'u etkin olmalıdır. Kapsam değişikliğinden sonra çıkış/giriş ile yeni token alın.

Güncelleme izni doğrudan cache yazma izni değildir. Checker aynı zamanda maker olabilir, ancak kendi talebine karar veremez. Kimlik, kullanıcı adından değil token'ın birebir eşleşen `iss` + `sub` değerlerinden alınır; JSON üzerinden gönderilemez. Keycloak ayarları bu kod tarafından değiştirilmez.

## 2. Frontend'e sunulan izinler

`GET /api/v1/agent/permissions` artık ortak izinleri döndürür:

```json
{
  "operations": {"read": true, "update": true, "approve": false, "reject": false},
  "pages": {"cacheOperations": true, "aiChat": true, "approvals": true}
}
```

`approvals`, update izni olan maker'ın kendi taleplerini görmesini de sağlar; başka kişilerin taleplerini görme yetkisi anlamına gelmez. Backend her istekte izinleri tekrar kontrol eder. İzinler değişirse eski sohbet bağlamı yeniden kullanılmaz. Frontend menü/düğme gizlemekle yetinmemeli; 401/403 ve değişen izinleri de işlemelidir.

## 3. Talep oluşturma ve gönderme

Tüm yolların öneki `/api/v1/agent` şeklindedir. Her istek `Authorization: Bearer <RPT>` taşır. Servis listesi ve tam request JSON ile arama kullanılır.

1. Kaydı bulup güncel cache `id` ve `version` değerlerini alın.
2. `POST /previews` ile önizleme oluşturun:

```json
{"cacheId": 123, "version": 0, "response": "{\"ad\":\"Yeni değer\"}", "reason": "Bilgi düzeltmesi"}
```

Önizleme cevabındaki `id` talep kimliğidir. Before/after JSON ve cache sürümü sunucuda sabitlenir. Taslak 15 dakika geçerlidir. Yeni bir içerik için yeni önizleme oluşturulur; gönderilmiş talebin içeriği değiştirilemez.

3. `POST /previews/{id}/submit` çağırın (body gerekmiyor). Yalnızca talebin sahibi gönderebilir. Cache henüz değişmez. Cevap talep detayını içerir.
4. Tekrarlanan submit, gönderilmiş talebin süresini uzatmaz. Bekleyen talep süresi varsayılan 24 saattir; `cacher.agent.approval-ttl` ile değiştirilebilir (pozitif, en fazla 30 gün). Bu süre cache geçerliliğini uzatmaz.

Eski `POST /previews/{id}/confirm` kalıcı olarak **410 / DIRECT_CONFIRM_DISABLED** döndürür. İkinci bir doğrudan kaydetme yolu yoktur.

## 4. Talepleri inceleme ve karar

| Metot ve yol | Kullanım |
|---|---|
| GET `/change-requests?view=MINE&page=0&size=25` | Kendi taslak/gönderilmiş/geçmiş talepleri |
| GET `/change-requests?view=REVIEW&status=PENDING_APPROVAL&page=0&size=25` | Başkalarının karar bekleyen talepleri |
| GET `/change-requests/{id}` | Yetki dahilinde detay ve önce/sonra JSON |
| POST `/change-requests/{id}/approve` | Onay ve cache veya tanım değişikliğinin uygulanması |
| POST `/change-requests/{id}/reject` | Gerekçeli red; cache ve tanımlar değişmez |

Liste ekranında maker için **Onay Listeleme**, approve veya reject izni olan checker için **Onay Listeleme/Güncelleme** başlığı gösterilir. “Talepler” seçimi yoktur; maker kendi taleplerini, checker başkalarının gönderilmiş taleplerini görür. Tablo kolonları: Talep No, Talep Açan Kişi, İşlem Tipi, Değişiklik Talep Zamanı, Değişiklik Sebebi, Durum. İstemci kolonu yoktur.

Opsiyonel `requestId` (en fazla 36), `actorName` (255) metin filtreleri, `operationType` işlem tipi ve `status` durum filtresi birlikte uygulanır. Eski API istemcileri için `serviceName` filtresi ve sıralaması desteklenmeye devam eder; arayüz İşlem Tipi kullanır. Metinler kısmi eşleşir; `%`, `_`, `[` joker olarak işlenmez. Servis filtresi servis adı veya koduyla, kişi filtresi saklanan kullanıcı adı veya kimliğiyle arar. Boş alanlar filtreye eklenmez. `sortBy=id|actorName|operationType|requestedAt|reason|status`, `direction=ASC|DESC`; varsayılan `requestedAt DESC`. Zaman alanı gönderilmiş taleplerde `submittedAt`, taslaklarda `createdAt` değeridir. Eşit sıralama değerleri talep kimliğiyle ayrılır. Durum sıralaması API durum kodlarına göredir; süresi dolmuş bekleyen talepler `EXPIRED` olarak sıralanır. Filtre veya sıralama değiştiğinde ekran ilk sayfaya döner. Ekran her sayfada 25 kayıt gösterir.

`requestedFrom` ve `requestedTo` opsiyonel ISO tarihleridir (`YYYY-MM-DD`). İkisi girilirse başlangıç ve bitiş günleri dahil arama yapılır; tek sınır da kullanılabilir. Türkiye saati (`Europe/Istanbul`) esas alınır. SQL sorgusu `requestedAt >= başlangıç günü 00:00` ve `requestedAt < bitişten sonraki gün 00:00` şeklindedir; son günün saniye altı kayıtları da kapsanır. Ters aralık 400 / `INVALID_DATE_RANGE` döndürür. Tarih filtresi sayfalama ve toplam sayı hesabından önce diğer filtrelerle birlikte uygulanır.

Liste cevabı `items`, `page`, `size`, `totalElements`, `totalPages` içerir. Varsayılan boyut 25; boyut 1–100, sayfa en az 0 olmalıdır. Sahiplik/yetki filtresi sayfalama ve toplam sayımından **önce** uygulanır. Liste JSON içeriklerini taşımaz; detay endpoint'i taşır. Başkasının gönderilmemiş taslağı checker'a bile gösterilmez. Yetki dışı talep ayrıntısı 404 döndürür.

Detay cevabı:

```json
{
  "request": {
    "id": "talep-uuid", "version": 1, "cacheId": 123,
    "serviceCode": "GIB", "status": "PENDING_APPROVAL",
    "actor": "maker-sub", "actorIssuer": "http://localhost:8180/realms/cacher",
    "reason": "Bilgi düzeltmesi", "createdAt": "...", "submittedAt": "...",
    "expiresAt": "...", "reviewedAt": null, "appliedAt": null, "legacyApplied": false
  },
  "beforeContent": "{\"ad\":\"Eski değer\"}",
  "afterContent": "{\"ad\":\"Yeni değer\"}",
  "reviewerSubject": null, "reviewerIssuer": null, "reviewComment": null,
  "canSubmit": false, "canApprove": true, "canReject": true
}
```

Onay/red body içindeki `version`, cache sürümü değil **detayın `request.version` alanıdır**:

```json
{"version": 1, "comment": "Kontrol edildi"}
```

Red için comment zorunlu; onay için isteğe bağlıdır. En fazla 1000 karakterdir. Sunucu kendi talebine kararı 403 `SELF_REVIEW_FORBIDDEN` ile engeller. Aynı checker'ın aynı kararı tekrar göndermesi ikinci kez yazmaz ve önceki kararı değiştirmez; her tekrar güncel yetki kontrolünden geçer. Diğer kararlar veya başka checker'ın kararı 409 döndürür.

## 5. Veri bütünlüğü ve durumlar

Akış: `DRAFT → PENDING_APPROVAL → APPROVED / REJECTED`. Süresi dolan talep `EXPIRED`; cache'i değişen, silinen veya cache süresi dolan talep `STALE` olur. Süre filtresi listede de uygulanır; işlem girişiminde terminal durum veritabanına kaydedilir.

Onay sırasında cache sürümü ve geçerliliği yeniden kontrol edilir. Talep/service/usage kilitleri, cache optimistic lock'u ve tek transaction sayesinde eşzamanlı karar yalnızca bir kez uygulanır. Audit kaydı yazılamazsa cache değişikliği de geri alınır. Cache silinmişse yeniden oluşturulmaz. Değişiklik ilgili client’ın cache'i kullanan bütün istemcilere yansır; `created_at`, cache key ve TTL yeniden başlatılmaz.

Hatalar: eksik kimlik 401, eksik izin 403, görünmeyen talep 404; `CHANGE_VERSION_CONFLICT`, `CHANGE_NOT_PENDING`, `CHANGE_EXPIRED`, `CHANGE_STALE`, `CACHE_EXPIRED` 409. Cache süresi dolmuş kayıtlar aramada salt okunur gösterilir; önizleme, gönderim ve onay aşamalarında da süre kontrol edilir. `CACHE_EXPIRED` durumunda taslak korunur ancak düzenleme engellenir; yalnızca aynı kaydı tekrar yüklemek süreyi yenilemez. Harici servis üzerinden yeni yanıt alındıktan sonra yeniden sorgulanmalıdır. Uygulama bu hatada otomatik ücretli servis çağrısı yapmaz. Geçersiz body/parametre 400. Silinmiş/değişmiş kayıtta güncel kayıt bulunarak yeni talep hazırlanmalıdır.

Modelin yazma/onay/red aracı bulunmaz. Response içeriği kullanıcı tarafından genel JSON editöründe düzenlenir; alana özel örnek değer veya liste elemanı eklenmez.

## 6. Veritabanı geçişi ve doğrulama

`V8__maker_checker.sql`, backend sonraki başlangıcında Flyway tarafından uygulanır. `cache_change` tablosuna durum, sürüm, gönderim/karar zamanları ve reviewer alanları eklenir. Önceki kayıtlar silinmez. Eski uygulanmış değişiklikler `APPROVED` + `legacy_applied=true` olur; gerçekte olmayan bir checker kimliği/onay zamanı üretilmez. Eski audit sahiplerinin `local-basic` issuer'ı Keycloak kullanıcısıyla eşleştirilmez. Bu nedenle sahiplik filtreli API'de görünmeyen eski audit kayıtları veritabanında korunur.

`V9__change_request_display_names.sql`, `actor_name` ve `service_name` alanlarını ekler. Onaya gönderim sırasında gönderenin doğrulanmış JWT `preferred_username` değeri talebe kaydedilir; eski taslaktaki ad-soyad bu değerle değiştirilir. Gönderilmiş talebin yeniden gönderilmesi kaydedilen kullanıcı adını değiştirmez. Yeni taslaklarda da yalnızca JWT `preferred_username` kullanılır; Keycloak kullanıcı adı ve servis adı talep anındaki haliyle saklanır; yetki kontrolü yine issuer + subject ile yapılır. İsmi çözülemeyen eski taleplerde kimlik yerine “İsim bilgisi bulunamadı” gösterilir; servis adı mevcut tanımdan alınır. Cache temizlense veya servis adı sonradan değişse de bu bilgiler talep üzerinde korunur.

`V15__reviewer_username.sql`, `cache_change.reviewer_username` alanını ekler. Onay veya red kararında karar verenin doğrulanmış JWT `preferred_username` değeri kaydedilir ve detay API’sinin `reviewerUsername` alanıyla döner. Onaylar ekranında **Kararı veren** alanı bu kullanıcı adını gösterir. Kararın aynı kullanıcı tarafından tekrar gönderilmesi, saklanan kullanıcı adını değiştirmez. Yetki, sahiplik ve tekrar kontrolü `reviewer_subject` + `reviewer_issuer` üzerinden devam eder. Eski kararların kullanıcı adları yalnızca subject bilgisinden çıkarılamadığından migration bu alana değer uydurmaz; eski veya kullanıcı adı eksik kayıtlarda “Kullanıcı adı bilgisi bulunamadı” gösterilir.

JDK 25 ve Docker ile doğrulama:

```bash
./gradlew test integrationTest keycloakIntegrationTest bootJar
```

SQL Server ve Keycloak testleri geçici Testcontainers ortamında çalışır; yerel realm ve uygulama veritabanını değiştirmez. Ücretli model API'sine çağrı yapılmaz. Bu testler kullanıcının yerel Keycloak ayarlarının doğrulandığı anlamına gelmez.

## Tanım ekranları ve Wizard

Client, Dış Servis, Bayatlama, İstek Şablonu, Yanıt Şablonu ekleme/güncelleme/silme işlemleri ve Wizard artık bu onay sürecini kullanır. Talep gönderimi sadece `cache_change` kaydı oluşturur; hedef tanım tabloları değişmez. İşlem Tipi bu ekranlardan hangisinin kullanıldığını kalıcı olarak saklar. Cache içeriği talepleri `CACHE_CONTENT` / “Cache İçeriği Güncelleme” olarak görünür.

Tanım talepleri doğrudan `PENDING_APPROVAL` durumunda başlar; ayrı preview/submit gerektirmez. Maker’ın doğrulanmış kullanıcı adı kaydedilir. Önceki değerler, önerilen değerler ve sürümler talepte saklanır. Maker kendi talebini onaylayamaz/reddedemez. Checker onayı tüm tanım yazıları ve audit güncellemesi ile aynı transaction içindedir. Sürüm/ilişki/tek şablon kuralları onayda yeniden kontrol edilir. Tanım çakışmasında istek uygulanmaz; talep reddedilebilir veya güncel bilgilerle yeni talep hazırlanabilir.

`V14__definition_approvals.sql` sonrası tanım taleplerinin `cache_id` ve `service_id` alanları null olabilir; `definition_payload` tanım işlemini ve bağımlı kayıtların anlık görüntülerini içerir. Eski cache taleplerinin kaynak ekranı tahmin edilmez; `CACHE_CONTENT` olarak korunur. İşlem tipi filtresi DB tarafında, sayfalama öncesinde uygulanır; sıralama ekran adlarına göredir.

Mevcut Keycloak izinleri yeterlidir: read + update talep göndermek için; bunlara ek approve/reject karar vermek için kullanılır. Onay sayfası erişim kuralları değişmez.
