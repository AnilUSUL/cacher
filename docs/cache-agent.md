# Cache Operasyonları

**Backend sözleşmesi değişti:** Ortak `cache-records` izinleri ve maker-checker akışı için [güncel rehberi](maker-checker.md) kullanın. Eski confirm endpoint’i 410 döner. Frontend geçişi tamamlandı; [güncel ekran rehberini](../frontend/README.md) kullanın. Aşağıdaki eski ekran/izin/doğrudan kaydetme açıklamaları önceki sürüme aittir. Model bağlantısı ve başlatma bilgileri geçerlidir.

Arayüz bağımsız frontend uygulamasında `http://localhost:5173/` adresinde çalışır. Agent servis/request content bilgisini sohbetten anlayıp araç çağrılarıyla kayıt bulur. Kullanıcı yeni response JSON’unu ayrı editöre kendisi girer, önce/sonra önizlemesini kontrol eder ve kaydeder.

## Başlatma

Arayüz React + Vite ile `frontend/` içinde bağımsız çalışır; Node.js 24 ve npm gerekir. Backend Gradle ile ayrı paketlenir; frontend derlemez veya sunmaz.
Canlı yenileme ve ön yüz testleri için [frontend yönergeleri](../frontend/README.md).

Model bağlantısı OpenRouter API üzerinden Z.ai GLM-5.3-Flash içindir. Sağlayıcı `fireworks/spot/flex` ile sınırlandırılmıştır. Varsayılan API model adı `z-ai/glm-5.3-flash`; `CACHER_AGENT_MODEL` ile değiştirilebilir. [OpenRouter anahtar sayfasında](https://openrouter.ai/settings/keys) bir API anahtarı oluşturun. Endpoint erişimi ve kotaları OpenRouter hesabınıza bağlıdır. Model anahtarını `OPENROUTER_API_KEY` ortam değişkeniyle verin. Zsh terminalinde:

```bash
read -s 'OPENROUTER_API_KEY?OpenRouter API anahtarı: '; echo
export OPENROUTER_API_KEY
export CACHER_AGENT_MODEL=z-ai/glm-5.3-flash
./scripts/run-agent.sh
```

Önceden 8080 portunda çalışan uygulamanızı durdurup bu komutla yeniden başlatın. MSSQL çalışıyor olmalı. WireMock agent güncellemeleri için gerekli değildir; agent GİB/MERSİS çağrısı yapmaz.

Backend artık Keycloak Bearer RPT kabul eder. `CACHER_AGENT_USERNAME` ve `CACHER_AGENT_PASSWORD` kullanılmaz. Keycloak realm/client/permission ayarları hazır olmalıdır; [backend RPT yapılandırmasına](keycloak.md#backend-rpt-geçişi-4-aşama) bakın. Başlatma script’i backend’i yalnızca `127.0.0.1` üzerinde dinletir.

**Frontend entegrasyonu:** Keycloak Authorization Code + PKCE ile girişten sonra tek **Cache Operasyonları** ekranı açılır. Cache görüntüleme ve güncelleme işlemleri aynı sohbetten seçilir. Mevcut Keycloak sayfa, okuma ve güncelleme izinleri her kayıt için uygulanır; ayrı süreç sayfaları yoktur.

Mevcut `application.yml` içinde agent varsayılanı açıktır (`CACHER_AGENT_ENABLED=true`); kapatmak için `CACHER_AGENT_ENABLED=false` verin. API anahtarı ayarlanmadan AI sohbeti 503 döner; sahte AI cevabı veya regex ile komut taklidi yoktur. Anahtar olmadan entegrasyon testleri taklit model ile çalıştırılır.

## Request body ile doğrudan arama

Sol menüden **Okuma/Güncelleme** ekranını açın. Yetkili olduğunuz kayıtlı servisi seçin, request body’nin tamamını JSON olarak girip **Kaydı sorgula** düğmesine basın. Form `POST /api/v1/agent/cache/search` çağırır; sohbet veya model çağrısı yapılmaz. **AI Sohbet** menüsü mevcut doğal dil akışını açar. İki ekranın sohbet ve taslakları menü değiştirirken korunur. **Onaylar**, kendi taleplerinizi ve yetkiniz dahilinde incelenecek talepleri gösterir.

Arama servis kodu ve tüm JSON içeriğini eşleştirir; `query_date DESC, id DESC` sırasındaki ilk eşleşmenin `response_cache_id` kaydına gider. Yanıtın `response_content` bilgisi Mevcut response alanında gösterilir. Nesne alan sırası ve boşluklar eşleşmeyi etkilemez; alan değerleri ve dizi sırası önemlidir. En güncel logun cache bağlantısı boşsa eski bir kayda dönülmez.

İlgili serviste sayfa + read izni olan kullanıcı yalnızca okuyabilir. Aynı servis için update izni de varsa Yeni response ve gerekçe alanları açılır. Güncelleme mevcut önizleme/onay akışıyla yapılır; sürüm kontrolü, audit ve cache süresinin korunması devam eder. Tüm kayıtlı servisler ortak cache izinlerini kullanır. Servis listesi `GET /api/v1/agent/services` ile yalnızca okunabilir servisleri döndürür; backend her arama ve yazmada izinleri yeniden kontrol eder.

Arama isteği:

```json
{"serviceCode":"GIB","requestContent":"{\"kimlikNo\":\"12300098706\",\"kimlikTipi\":6}"}
```

`requestContent`, tam JSON body’nin metnidir (en fazla 100.000 karakter). Geçersiz/null JSON 400, yetkisiz servis 403, eşleşmeyen log veya cache 404 döner. Dış servise istek atılmaz; yeni cache/log oluşturulmaz. Ek Keycloak izni veya veritabanı migration’ı gerekmez. Yeni endpoint’ler için backend yeniden başlatılmalıdır.

## Kullanım

Frontend ilk mesajda `domain: OPERATIONS` ile ortak sohbet oluşturur ve sonraki tüm servis işlemlerinde aynı `conversationId` kullanır. Görüntüleme isteyen kullanıcı, güncelleme yetkisi olsa bile kaydı salt okunur açar. Güncelleme açıkça istenirse ve ilgili servis için yetki varsa düzenleme/önizleme/kaydetme adımları açılır. Model arama yapar; JSON değişikliğini kullanıcı editörde girer ve onaylar. [Sohbet sözleşmesi](#sohbet-api-sözleşmesi).

Örnekler: “GIB servisindeki cache kaydını görüntülemek istiyorum” veya “MERSIS servisindeki cache kaydını güncellemek istiyorum”. Servis kodu veya tam request eksikse sohbetten istenir. Bulunan kaydı kullanıcı seçer; otomatik ekran geçişi yapılmaz.

1. “MERSIS servisinde request içeriği `{"kullaniciAdi":"Ali","kullaniciAdiSoyadi":"Veli","detayReferansNo":"202603041234"}` olan cache kaydını güncellemek istiyorum.” yazın. Eksik bilgi varsa agent sorar.
2. Bulunan kayıt düğmesini seçin; mevcut içerik ve sürüm yüklenir.
3. **Yeni response** alanına tam JSON yanıtını ve gerekçeyi girin. Bu işlem JSON alanlarına kısmi yama yapmaz; yanıtın tamamını değiştirir.
4. **Değişikliği önizle** ile eski/yeni içeriği karşılaştırın.
5. **Bu değişikliği onayla ve kaydet** ile uygulayın. Diğer istemcilerin aynı cache kaydından aldığı yanıt da güncellenir.
6. Kaydettikten sonra aynı kayıt seçili kalır; güncel response ve sürüm otomatik yüklenir. Yeni düzenlemeyi ve gerekçeyi girip tekrar önizleyebilirsiniz; yeniden sohbetten arama gerekmez. Güncel sürüm yüklenemezse bilgi kutusundaki **Tekrar dene** ile devam edin. Bu düğme mevcut taslağı DB'deki güncel içerikle değiştirir; onay isteğini tekrar göndermez.

Önizlemede eklemeler ve değişen değerlerin yeni hali yeşil, kaldırılanlar ve eski değerler kırmızıdır. `+`/`−` işaretleri renkleri destekler. Nesne alan sırası ve boşluk farkları işaretlenmez; diziler indekslerine göre karşılaştırılır. JSON olmayan eski yanıtlar metin olarak gösterilir.

Sohbet metni ve servis/request content arama parametreleri model sağlayıcısına gönderilir. Cache response içeriği ve ayrı editöre yazılan yeni response modele gönderilmez. Response içeriğini sohbet alanına yapıştırırsanız sohbetin parçası olarak gönderilir. Model sağlayıcısının veri kullanım koşullarını değerlendirin; yerel denemelerde test verisi kullanın.

Arama aracı `request_log` tablosunda servis kodu ve tam JSON request içeriğini eşleştirir. `query_date DESC, id DESC` sıralamasıyla ilk kaydı seçer ve o kaydın `response_cache_id` bağlantısını kullanır. İstemci koduna göre filtrelemez. Tarihler eşitse büyük id seçilir. En güncel logun cache bağlantısı boşsa eski loga veya cache key aramasına dönmez; cache bulunamadığını bildirir. Log yoksa istek kaydı bulunamadığını bildirir. VKN zorunlu değildir; tüm JSON alanları eşleşmelidir. Nesne alan sırası ve boşluklar dikkate alınmaz; dizi sırası ve değerler korunur. Eski loglar da bu kuralla okunur. Loglar servis bazında 100 kayıtlık dilimlerle en yeniden eskiye taranır; büyük geçmişlerde tarama maliyeti artabilir. Servis kodları veritabanından gelir; liste yalnızca kullanıcının izinli olduğu servisleri ve bu servislerdeki güncelleme yetkisini içerir. Bulunmayan kaydı agent oluşturmaz. Güncelleme doğal dildeki “kaydet” sözüyle çalışmaz; son işlem önizleme düğmesinden yapılır.

## Davranış ve kayıt

- `response_cache.id`, cache anahtarı ve `service_usage_id` korunur. İçerik JSON, içerik tipi `application/json;charset=UTF-8` olur.
- `created_at` ve mevcut kullanım tanımı korunur; onay işlemi TTL’yi yeniden başlatmaz. Süresi dolmuş bir kaydı düzenlemek onu tekrar geçerli yapmaz. TTL kapalıysa güncelleme reddedilir.
- İlk önizleme 15 dakika geçerlidir. Kayıt sürümü değişirse **409**, kayıt temizlenmişse **404** döner. Frontend taslak ve gerekçeyi korur; “Güncel kaydı yükle” ile mevcut response/sürüm yenilenir. Kayıt yoksa aramaya dönülebilir. Önizleme süresi dolduysa düzenleme adımında yeni önizleme hazırlanır.
- Aynı önizlemeyi iki kere onaylamak ikinci kez güncellemez. Önizleme oluşturulduğu kullanıcıya bağlıdır.
- Onay yanıtı alınamazsa frontend başarı varsaymaz; aynı önizleme ID'sini koruyup kullanıcıya “Kaydetmeyi yeniden dene” seçeneği sunar. Önceki onay uygulanmışsa tekrar uygulanmaz; uygulanmamışsa bu deneme kaydeder. Otomatik yazma tekrarı yapılmaz. [Oturum ve hata davranışları](../frontend/README.md#oturum-ve-hata-deneyimi--5-adım).
- Cache düzenleme ve işlem geçmişi aynı transaction’da kaydedilir. Dış servis çağrısı ve yeni proxy `request_log` kaydı oluşturulmaz.
- V4 migration’ı `cache_change` tablosunu oluşturur: kullanıcı, gerekçe, cache kimliği/sürümü, eski/yeni içerik, önizleme ve onay zamanları. `applied_at` boşsa henüz uygulanmamıştır. Eski cache silinse de işlem geçmişi korunur. Bu tablo için otomatik saklama/temizleme politikası henüz yoktur.
- Cache güncellemesi proxy ve scheduler ile aynı servis → kullanım kilit sırasını kullanır. İstek loglarının mevcut cache bağlantıları korunur.

## Agent yapısı

`AgentModel` sağlayıcı arayüzü, `OpenRouterAgentModel` OpenRouter Chat Completions bağlantısı, `CacheAgentService` en fazla beş adımlı araç döngüsüdür. Model yalnızca `list_services` ve `find_cache` araçlarını kullanır. Tüm aramalar servis kodu ve tam request JSON ile yapılır. Yalnızca kimlik numarası verilmişse agent tam request JSON ister, eksik alanları tahmin etmez. SQL, URL erişimi veya cache yazma aracı yoktur. `CacheEditorService` kullanıcı tarafından verilen JSON’un doğrulanmasını, sürüm kontrolünü ve transaction’ı yönetir. `AgentConversationService` geçmişi V5 migration ile oluşturulan `agent_conversation` tablosunda saklar; uygulama yeniden başlatılsa da aynı kullanıcı ve conversation ID ile devam edilebilir. Önizleme ve işlem geçmişi de DB’dedir.

Agent endpoint’leri yalnızca `Authorization: Bearer <RPT>` ile kimlik doğrular. JWT imzası, issuer, audience, süre ve zorunlu kimlik alanları doğrulanır. Yetki yalnızca `authorization.permissions` içindeki bilinen resource adı + scope çiftlerinden gelir; rol fallback'i yoktur. Sayfa + okuma izni gerekir; önizleme/kaydetme için güncelleme izni de zorunludur. Servis koduna özel iş akışı bulunmaz. [İzin matrisi](keycloak.md#backend-rpt-geçişi-3-aşama). `/api/v1/service-calls/**` endpoint’inin mevcut davranışı korunmuştur.

| Endpoint | İşlem |
|---|---|
| GET `/api/v1/agent/session` | Token kimliği: subject, issuer, username, expiresAt |
| GET `/api/v1/agent/permissions` | Sayfa görünürlüğü ve etkin read/update izinleri |
| POST `/api/v1/agent/conversations` | `{"domain":"OPERATIONS"}` ile ortak sohbet oluşturma; 201 döner |
| POST `/api/v1/agent/chat` | `{"conversationId":"UUID","message":"..."}` ile sohbet |
| DELETE `/api/v1/agent/conversations/{id}` | Kullanıcının sohbetini ve geçmişini silme; 204 döner |
| GET `/api/v1/agent/services` | Okuma izni olan kayıtlı servis kodları |
| POST `/api/v1/agent/cache/search` | `serviceCode` + tam JSON metni `requestContent` ile en güncel loga bağlı cache araması |
| GET `/api/v1/agent/cache/{id}` | Düzenlenecek güncel cache |
| POST `/api/v1/agent/previews` | `cacheId`, `version`, `response` (JSON metni), `reason` |
| POST `/api/v1/agent/previews/{id}/confirm` | Önizlemeyi uygulama |

GET/POST/DELETE dahil tüm agent isteklerinde Bearer header gerekir. Cookie ve CSRF header gönderilmez; frontend fetch isteklerinde `credentials: 'omit'` kullanılmalıdır. `/session` artık oturum oluşturmaz.

### Sohbet API sözleşmesi

1. Keycloak RPT ile `GET /api/v1/agent/session` ve `GET /api/v1/agent/permissions` çağrılır. Sonraki her istekte Bearer header gönderilir.
2. `POST /api/v1/agent/conversations` çağrılır:

   ```json
   {"domain":"OPERATIONS"}
   ```

   Cevap `id`, `domain`, `createdAt`, `expiresAt` alanlarını içerir. ID sunucu tarafından oluşturulur. Sahip bilgisi request'ten alınmaz; doğrulanmış kullanıcı kimliğinden belirlenir. `OPERATIONS`, izinli cache işlemlerini aynı sohbette toplar. Ortak okuma izni gerekir. Her araç çağrısı hedef servisin gerçek izinleriyle kontrol edilir. `CACHE` sohbet alanı API uyumluluğu için desteklenir; yeni arayüz yalnızca `OPERATIONS` kullanır.

3. Dönen ID her mesajda gönderilir:

   ```json
   {"conversationId":"sunucudan-donen-UUID","message":"GIB cache kaydını bul"}
   ```

   Cevap `message`, `records` ve `recordActions` alanlarını içerir. `recordActions` kayıt ID’sini `VIEW` veya `UPDATE` değerine eşler (örnek: `{"7":"VIEW","8":"UPDATE"}`). Eksik işlem bilgisi frontend’de salt okunur kabul edilir. UPDATE ayrıca ilgili kaydın servis yetkisini gerektirir. Ham model geçmişi istemciye açılmaz.
4. Sıfırlamak için `DELETE /api/v1/agent/conversations/{id}` çağrılır; sonraki sohbet için yeni ID oluşturulur. Eski `DELETE /chat` kaldırılmıştır. ID'siz eski `POST /chat` 400 döner; session tabanlı uyumluluk yolu yoktur.

V7 migration’ı ortak sohbet alanını ve `access_scope` sütununu ekler; cache/istek logu verilerini değiştirmez. Uygulama yeniden başlatıldığında Flyway uygular. Ortak sohbetin etkin izinleri değişirse eski geçmiş modele gönderilmeden `409 CONVERSATION_CHANGED` döner; yeni sohbet gerekir. Frontend izin değişikliğinde karma sohbet, kayıt ve taslakları temizler. İzinler aynı kalan token yenilemesi sohbeti/taslağı korur.

Sahiplik her mesaj ve silme işleminde kontrol edilir. Başkasına ait veya bulunmayan ID için aynı `404 CONVERSATION_NOT_FOUND` cevabı verilir. Sahiplik JWT issuer + subject üzerinden belirlenir; preferred_username yalnızca gösterim içindir. Eski Basic sohbetleri ve önizlemeleri aynı görünen kullanıcı adı üzerinden devralınmaz.

Sohbet oluşturulduktan itibaren varsayılan 8 saat geçerlidir (`CACHER_AGENT_CONVERSATION_TTL`). Mesajlar bu süreyi uzatmaz. Süresi dolmuş sohbet `410 CONVERSATION_EXPIRED` döner; sahibi silip yeni sohbet başlatabilir. Süre dolması veriyi otomatik silmez; bu aşamada otomatik geçmiş temizleme işi eklenmemiştir.

Model çağrısı sırasında DB transaction/kilidi açık tutulmaz. Kısa bir transaction ile işlem rezervasyonu alınır; aynı sohbete eşzamanlı mesaj `409 CONVERSATION_BUSY` döner. Rezervasyon varsayılan 15 dakika geçerlidir (`CACHER_AGENT_CONVERSATION_PROCESSING_TIMEOUT`); bu süre uygulama kapanması gibi durumlarda sohbetin kilitli kalmasını önler. Süresi dolan veya başka işlem tarafından devralınan rezervasyonun yanıtı kaydedilmez (`409 CONVERSATION_CHANGED`). Silinen sohbet, geç gelen model yanıtıyla yeniden oluşturulmaz.

Geçmiş yalnızca başarılı tur sonunda kaydedilir. Model/araç döngüsü hatasında önceki geçmiş korunur. 100 geçmiş öğesi ve 60.000 karakter sınırları hem yeni mesaj hem model çıktısı sonrasında uygulanır. API mesaj sınırı 4.000 karakterdir. Başarısız yazma sonucu frontend'e başarılı yanıt verilmez.

Kaynaklar: [OpenRouter model API belgesi](https://openrouter.ai/z-ai/glm-5.3-flash), [Spring Security JWT Resource Server](https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html).

## AGENTS.md ve SKILL.md

Agent talimatları Java içindeki sabit metin yerine şu kaynaklardan yüklenir:

- `src/main/resources/agent/AGENTS.md`: genel davranış ve sınırlar.
- `src/main/resources/agent/skills/cache-update/SKILL.md`: servis/request content araması ve kullanıcının JSON güncelleme akışı. `name` ve `description` YAML metadata alanlarıdır.

`AgentInstructions` bu iki dosyayı başlangıçta UTF-8 olarak okuyup sırasıyla birleştirir. `OpenRouterAgentModel` her model isteğinde bu metni `messages` listesindeki `system` mesajına ekler. İlk sürümde tek skill her zaman yüklenir; metadata'ya göre otomatik seçim yapılmaz. Eksik veya boş dosya uygulamanın başlangıcında açık bir hata üretir.

Bu dosyalar Spring Boot uygulamasına ait çalışma talimatlarıdır; Codex'e skill kurmaz ve Codex oturumunu uygulamaya bağlamaz. Dosyalar JAR içine paketlenir. Değişiklikten sonra `bootRun` kullanıyorsanız uygulamayı yeniden başlatın; JAR ile çalışıyorsanız `./gradlew bootJar` ile yeniden paketleyip yeni JAR'ı başlatın. Canlı dosya yenileme yoktur.

Java araç tanımları, izin verilen araç listesi, JSON doğrulama, sürüm kontrolü, kullanıcı onayı ve transaction kuralları kodda kalır. Markdown dosyasına bir araç adı eklemek o aracı kullanılabilir hale getirmez. Yeni bir skill dosyası da mevcut yükleyiciye eklenmedikçe modele gönderilmez.

## OpenRouter bağlantısı ve hata davranışı

- Endpoint: `POST https://openrouter.ai/api/v1/chat/completions`.
- Model: `z-ai/glm-5.3-flash`. Model sayfasının URL'sindeki `glm-5-3-flash` API model adı değildir.
- Kimlik doğrulama: `Authorization: Bearer <OPENROUTER_API_KEY>`. API anahtarı URL'ye veya loglara yazılmaz; boşsa model isteği yapılmaz.
- İstekler streaming olmadan gönderilir. Yanıt sınırı 8192 token, istek zaman aşımı 120 saniyedir.
- `reasoning_effort=low` kullanılır. NVIDIA’ya özgü `chat_template_kwargs` gönderilmez.
- Araç tanımları `tools[].function`, araç sonuçları `role=tool` ve `tool_call_id` ile gönderilir. Araç kimlikleri ve sağlayıcı mesajının `reasoning` ve `reasoning_details` içeriği takip eden tur için korunur; reasoning kullanıcıya gösterilmez.
- 429, `AGENT_QUOTA_EXCEEDED`; 402, `AGENT_INSUFFICIENT_CREDITS`; 404, `AGENT_PROVIDER_UNAVAILABLE`; 400/401/403, `AGENT_CONFIGURATION_ERROR`; diğer başarısız HTTP yanıtları `AGENT_PROVIDER_ERROR` olarak gösterilir. Network ve timeout hataları ayrıca ele alınır. Sağlayıcının ham hata gövdesi kullanıcıya taşınmaz.
- Otomatik retry veya başka modele geçiş yoktur. Bir sohbet turu birden fazla model isteği yapabilir.
- Kesilmiş, boş veya geçersiz araç yanıtları reddedilir. Model yalnızca servis listeleyebilir ve cache arayabilir; cache güncellemesi kullanıcının önizleme/onay adımında kalır.

## Önceki sağlayıcıdan geçiş

`OPENROUTER_API_KEY` değişkenini ayarlayın. Terminal/IDE'de eski `CACHER_AGENT_MODEL` değerini silin veya `z-ai/glm-5.3-flash` yapın. Uygulamayı yeniden başlatıp yeni sohbet açın. `GEMINI_API_KEY` ve `NVIDIA_API_KEY` artık kullanılmaz. Agent girişinde artık Keycloak RPT kullanılır; eski yerel parola ayarı kaldırılmıştır.

Testler OpenRouter HTTP yanıtlarını taklit eder; gerçek API erişimi için kendi OpenRouter anahtarınızla bir sohbet isteği gönderin.

## Sağlayıcı yönlendirmesi

Her model isteğinde aşağıdaki sabit ayar gönderilir:

```json
{
  "provider": {
    "only": ["fireworks/spot/flex"],
    "order": ["fireworks/spot/flex"],
    "allow_fallbacks": false,
    "require_parameters": true
  }
}
```

Bu kural tüm araç döngüsü turlarında geçerlidir. Yalnızca `fireworks/spot/flex` uç noktasına izin verilir; kullanılamazsa başka sağlayıcıya geçilmez. `require_parameters=true` ile araçlar dahil gönderilen parametrelerin desteklenmesi gerekir. Model sabittir; model fallback listesi gönderilmez. Uygulama ek bir tekrar döngüsü çalıştırmaz. Model erişimi, bu uç noktanın kullanılabilirliği ve kredi durumu gerçek API anahtarıyla doğrulanmalıdır. Ayrıntılar: [OpenRouter sağlayıcı yönlendirmesi](https://openrouter.ai/docs/guides/routing/provider-selection).

[OpenRouter yönlendirme belgesi](https://openrouter.ai/docs/guides/routing/provider-selection).

## Request content ve cache key

`find_cache` parametreleri `serviceCode` ve `requestContent` (tam request body’nin JSON metni) şeklindedir. Sohbet mesajı en fazla 4.000 karakterdir. Cache key zaten tüm request body’den üretilir; VKN’ye özel bir anahtar yoktur. SHA-256 girdisi servis kimliği, URL, HTTP metodu, içerik tipi ve alan adları sıralanmış JSON gövdesini içerir. İstemci kodu anahtara katılmaz. Aynı servis ve aynı içerik farklı istemcilerde ortak cache kullanır; herhangi bir alanın değeri değişirse farklı key oluşur. Anahtar algoritması korunmuştur; mevcut cache kayıtlarını yeniden üretmek gerekmez.

## Ortak ekran doğrulaması — 26 Ekim 2026

- 128 frontend testi, 121 backend testi, 42 MSSQL entegrasyon testi ve 3 gerçek Keycloak RPT testi başarılı (toplam 294).
- `npm --prefix frontend run build` ve `./gradlew bootJar` başarılı; bağımsız paketleme korunur.
- Ortak sohbetten servisler arası geçiş, VIEW/UPDATE ayrımı, kayıt bazında karma yetkiler, geciken yanıtların yetki değişikliğinde atılması ve taslağın değişmeyen izinlerle korunması test edildi.
- V7 geçişi ve OPERATIONS sohbetinin izin kapsamıyla MSSQL'e yazılması izole veritabanında doğrulandı. Gerçek Keycloak RPT ile ortak sohbet açma, farklı kullanıcıyı reddetme ve daraltılmış RPT ile eski geçmişi modele göndermeden reddetme test edildi.
- Tarayıcıda yeni Cache Operasyonları giriş ekranı açıldı. Bu değişiklik için oturum açmış kullanıcıyla canlı LLM akışı denenmedi; model davranışı otomatik testlerde taklit edildi.
- Yerel backend yeniden başlatılmadı ve kullanıcı veritabanına bu çalışma sırasında migration uygulanmadı. Yeni backend başlangıcında V7 otomatik uygulanır; mevcut cache ve request log verilerini değiştirmez. Keycloak kaynak/policy değişikliği gerekmez.

## Genel cache sohbeti geçişi

V16 migration desteklenmeyen eski sohbet alanlarını `OPERATIONS` alanına taşır. Sohbet sahibini, geçmişini ve geçerlilik süresini korur; taşınan sohbetlerin işlem rezervasyonunu temizleyerek geç gelen yanıtların geçmişi değiştirmesini engeller. Uygulanmış migration dosyaları değiştirilmez. Editör mevcut JSON'u aynen yükler; alana özel örnek veri üretmez.
