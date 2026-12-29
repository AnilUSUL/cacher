# Cache Operasyonları — bağımsız React uygulaması

Frontend ve Spring Boot backend aynı depoda iki bağımsız uygulamadır. Frontend yalnızca HTTP API kullanır; Java/Gradle'a ihtiyaç duymaz. Backend frontend'i derlemez veya JAR'a eklemez.

## Çalıştırma ve paketleme

Node.js 24 kullanın (`.nvmrc`: 24.19.0). Node 18 desteklenmez:

```sh
cd frontend
nvm install
nvm use
npm ci
npm run dev
```

Arayüz: **http://localhost:5173/**. Backend ayrı terminalde depo kökünden `./scripts/run-agent.sh` ile başlatılır. Backend'in güncel olması ve V8 Flyway migration'ının uygulanmış olması gerekir.

```sh
npm test
npm run build
npm run preview
```

Paket `frontend/dist/` dizinidir; bağımsız bir statik HTTP sunucusuna dağıtılır. `npm run preview` yerel 4173 portunda paket kontrolüdür. `dist` backend'e kopyalanmaz. Frontend dışında, depo kökünden backend `./gradlew test bootJar` ile paketlenebilir.

Varsayılan API origin'i localhost için `http://localhost:8080`, 127.0.0.1 için `http://127.0.0.1:8080` olur. Başka bir adres için:

```sh
VITE_API_BASE_URL=http://localhost:8081 npm run dev
VITE_API_BASE_URL=https://api.example.com npm run build
```

Sadece origin verin; `/api/v1/agent` eklemeyin. Değer build sırasında derlenir. Geliştirme proxy'si yoktur; backend CORS listesine frontend origin'i eklenmelidir. Varsayılan listede localhost/127.0.0.1 için 5173 ve 4173 bulunur. Farklı origin'ler `CACHER_AGENT_ALLOWED_ORIGINS` ile virgülle ayrılarak verilir.

## Keycloak ve ortak izinler

| Vite değişkeni | Varsayılan |
|---|---|
| `VITE_KEYCLOAK_URL` | `http://localhost:8180` |
| `VITE_KEYCLOAK_REALM` | `cacher` |
| `VITE_KEYCLOAK_CLIENT_ID` | `cacher-web` |
| `VITE_KEYCLOAK_AUDIENCE` | `cacher-api` |

`cacher-web`, public SPA client olmalıdır: Client authentication Off, Standard flow On, PKCE S256. Direct access grants kapalı kalır. Redirect URI'ler `http://localhost:5173/*` ve `http://127.0.0.1:5173/*`; post logout URI'leri bu adreslerin `/` kökü; Web origins bu iki origin'dir. Preview için 4173 ayrıca tanımlanır. Üretimde gerçek HTTPS origin'i kullanılır. Client secret ve model API anahtarı frontend'e veya `VITE_*` değişkenlerine konulmaz.

`cacher-web` için **Full Scope Allowed kapalıysa**, istemcinin dedicated client scope / Scope bölümündeki rol kapsamına `cacher-api` rollerini ekleyin: `cache-reader`, `cache-maker`, `cache-checker`. Bu bir kullanıcıya rol atama işlemi değildir; kullanıcının zaten sahip olduğu rollerden hangilerinin token’a girebileceğini belirler. Kullanıcıya veya grubuna ayrıca uygun rol atanmalıdır. Varsayılan `roles` client scope'u ve client-role mapper'ı da etkin kalmalıdır.

“Bu uygulama için erişim izniniz bulunmuyor.” mesajı Keycloak'ın RPT isteğine 403 verdiğini belirtir; backend'in işlem 403'ünden farklıdır. Kullanıcının grup üzerinden gelen etkin rollerini, `cacher-web` rol kapsamını ve permission–policy bağlantılarını kontrol edin. Rol kapsamı değiştiğinde uygulamadan çıkış yapıp tekrar giriş yapın; eski access token yeni rol bilgisini taşımaz.

Giriş Authorization Code + PKCE ile yapılır. Frontend RPT isterken `audience=cacher-api`, `response_include_resource_name=true` kullanır. İzin filtresi göndermez; Keycloak kullanıcının haklarını döndürür. OAuth/RPT tokenları yalnızca bellekte tutulur. Backend istekleri `Authorization: Bearer <RPT>` taşır; cookie ve Basic login kullanılmaz.

**Tüm kayıtlı servislerde ortak izinler kullanılır.** Backend `/permissions` yanıtı kullanılır:

```json
{
  "operations": {"read": true, "update": true, "approve": false, "reject": false},
  "pages": {"cacheOperations": true, "aiChat": true, "approvals": true}
}
```

Rol isimlerinden veya eski iç içe izin formatlarından izin türetilmez. Görüntüleme read; düzenleme ve talep gönderimi read+update; karar read+update+approve/reject gerektirir. Kaynak `cache-records` bütün kayıtlı servisleri kapsar; servis isimleri frontend'de GIB/MERSIS ile sınırlandırılmaz. Backend her istekte izin ve sahipliği yeniden denetler.

## Ekranlar

Sol menü sırası **Onay İşlemleri**, **Cache Okuma/Güncelleme**, **AI Sohbet** şeklindedir. Yalnızca izinli menüler görünür. Servisler aynı arama ve düzenleme akışını kullanır.

- **Cache Okuma/Güncelleme:** `/services` listesinden servis seçilir ve tam request JSON girilir. `/cache/search` en güncel eşleşen request log'un bağlı cache'ini getirir. Model çağrısı yapılmaz. Okuyucu salt okunur yanıt görür; maker düzenleyebilir.
- **AI Sohbet:** Kullanıcı işlemini doğal dilde anlatır. `OPERATIONS` sohbeti servisler arasında kullanılabilir. Agent yalnızca `list_services` ve `find_cache` araçlarını kullanır. Kayıt araması için servis kodu ve tam request JSON gerekir. Yalnızca kimlik numarası verilirse tam request istenir. Kayıt bulunduğunda kullanıcı seçerek görüntüleme/düzenleme adımına geçer. VIEW niyeti, update izni olsa bile salt okunur açılır. Editör mevcut response içeriğini olduğu gibi yükler; otomatik örnek veri eklemez.
- **Onay İşlemleri:** Maker için **Onay Listeleme**, approve veya reject izni olan checker için **Onay Listeleme/Güncelleme** başlığı gösterilir. Maker kendi, checker başkalarının gönderilmiş taleplerini görür; “Talepler” seçimi yoktur. Talep No, Talep Açan Kişi, Servis İsmi, Durum ve Talep zamanı başlangıç/bitiş tarihi filtreleri opsiyoneldir. Tarih aralığı Türkiye saatine göre iki günün tamamını kapsar; tek sınır da kullanılabilir. Ters tarih aralığı kabul edilmez. Talep açan kişi için Keycloak kullanıcı adı (`preferred_username`) gösterilir; çözülemeyen eski kimliklerde “İsim bilgisi bulunamadı” yazılır. Altı kolonun başlıklarına tıklayarak artan/azalan sıralama yapılır. Sunucuda 25 kayıtlık sayfalama kullanılır; yetki, metin ve durum filtreleri sayfalama öncesinde uygulanır. Talep numarası ilk 8 karakter ve “…” ile gösterilir; üzerine gelince tam numara görünür. Tıklayarak tam kimlik üzerinden detay açılır.

Menüler arasında sohbet ve editör taslağı bellekte korunur. İzin/kimlik değiştiğinde eski içerik temizlenir; gönderilmiş talepler veritabanında kalır. RPT yenilenirken çalışma alanı gizlenir ve işlemler duraklatılır. Aynı izinlerle yenileme taslağı kaybettirmez.

## Maker akışı

1. Kaydı bulun, seçin ve yeni response'u JSON editöründe düzenleyin.
2. Gerekçe girip **Değişikliği önizle** düğmesine basın. Değişiklik yoksa kırmızı bilgi kutusu gösterilir.
3. Önce/sonra farklarını inceleyin. Eklenen/yeni değerler yeşil, kaldırılan/eski değerler kırmızıdır.
4. **Onaya gönder**: `POST /previews/{id}/submit`. **Cache henüz değişmez.** Yeşil bilgi kutusu bunu açıklar; editörde mevcut response eski içeriği göstermeye devam eder.
5. Durumu **Onay İşlemleri** üzerinden takip edin. Aynı kaydı tekrar aramadan yeni bir taslak hazırlayabilirsiniz. Aynı cache sürümü için farklı talepler varsa ilk onaydan sonra diğerleri eski sürüm olarak reddedilebilir; güncel veriden yeniden hazırlanmalıdır.

Önizleme 15 dakika; gönderilmiş talep varsayılan 24 saat geçerlidir. Cache'in kendi süresi bağımsızdır ve onayla uzamaz. Eski `/confirm` endpoint'i kullanılmaz.

## Checker akışı

1. **Onay Listeleme/Güncelleme** ekranında Durum filtresini **Onay bekliyor** seçip **Filtrele** düğmesine basarak listeden talebi açın.
2. Gerekçeyi, önce/sonra JSON farklarını ve talep bilgilerini kontrol edin. Önerilen içerik bu ekranda değiştirilemez.
3. Yetkiniz varsa **Değişikliği onayla** veya **Talebi reddet** seçin. Red açıklaması zorunludur; açıklama en fazla 1000 karakterdir.
4. Onay, bütün istemcilerin ortak cache'ine uygulanır; oluşturulma zamanı ve TTL korunur. Red cache'i değiştirmez. Kullanıcı kendi talebine karar veremez (`iss` + `sub` karşılaştırılır).

Karar isteği detayın `request.version` alanını gönderir; cache sürümü veya yeni JSON göndermez. UI izinleri, backend'in `canApprove/canReject/canSubmit` bayrakları ve durum birlikte değerlendirilir. Terminal/süresi dolmuş taleplerde karar düğmeleri görünmez. Onay bu oturumda gerçekleşirse açık editörlere güncel cache'i yükleme uyarısı verilir; taslak korunur.

## Hata ve tekrar davranışı

- 401'de yalnızca GET otomatik bir kez yenilenebilir; yazma otomatik tekrarlanmaz. 403, RPT/izinleri yeniden aldırır. Yetki yenilenirken eski veri gizlenir.
- Gönderim sonucu belirsizse aynı önizleme kimliği korunur; kullanıcı **Gönderimi yeniden dene** ile aynı talebi gönderir. İkinci talep oluşmaz.
- Karar sonucu belirsizse önce **Talep durumunu kontrol et** GET çağrısı yapılır. Sonuçlanmışsa durum gösterilir; bekliyorsa ancak kullanıcı **Aynı işlemi yeniden dene** düğmesine basınca aynı kimlik/sürüm/açıklamayla tekrar gönderilir.
- 409 sürüm/durum çakışmasında eski karar detayı kapatılır; kullanıcı güncel talebi yeniden açmalıdır. Backend eski cache verisinin üzerine yazılmasını engeller.
- `CHANGE_EXPIRED/CHANGE_NOT_FOUND` yeni önizleme gerektirir. `CACHE_CHANGED/CACHE_NOT_FOUND/CHANGE_STALE` durumunda editör taslağı korunur; **Güncel kaydı yükle** ile mevcut response yenilenir. Cache kaybolmuşsa aramaya dönülebilir.

API detayları: [Maker-checker sözleşmesi](../docs/maker-checker.md). Otomatik frontend testlerinde HTTP/Keycloak yanıtları taklit edilir; gerçek kullanıcı/realm/veritabanıyla kabul testi yerine geçmez.

Kurumsal giriş: Giriş yap düğmesi varsayılan olarak `mock-adfs` sağlayıcısına `kc_idp_hint` ile yönlendirir. Sağlayıcı alias değeri `VITE_KEYCLOAK_IDP_HINT` ile değiştirilebilir. Ana Keycloak realm’inde bu alias ile etkin bir kimlik sağlayıcısı bulunmalıdır.
