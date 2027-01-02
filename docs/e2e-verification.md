# Cache işlemlerinin doğrulanması

Bu rehber genel cache işlemleri, yetkilendirme ve onay akışlarının doğrulama kapsamını tanımlar. Otomatik testler yerel kullanıcı veritabanını veya Keycloak realm'ini değiştirmeyen izole test ortamlarını kullanır. Gerçek model ve tarayıcı kontrolleri otomatik testlerden ayrı değerlendirilir.

## Son otomatik doğrulama — 27 Aralık 2026

| Grup | Geçen test |
|---|---:|
| Backend birim/HTTP/H2 | 218 |
| MSSQL entegrasyonu | 127 |
| Keycloak RPT entegrasyonu | 4 |
| Frontend | 288 |

Hata veya atlanan test yok. Backend JAR ve frontend üretim paketi oluşturuldu. Bu otomatik testler izole ortamlarda çalıştı. Canlı migration ve tarayıcı kontrolleri aşağıda ayrıca raporlanmıştır.

## Son canlı doğrulama — 27 Aralık 2026

MSSQL, Keycloak, yerel SAML test sağlayıcısı ve mock servisler mevcut volume'lar korunarak başlatıldı. Backend güncel JAR ile `127.0.0.1:8080`, bağımsız frontend `127.0.0.1:5173` üzerinde çalıştırıldı.

### V16 migration

- Flyway canlı veritabanını V15'ten V16'ya taşıdı. `flyway_schema_history` üzerinde `16 / generic cache conversations / success=1` doğrulandı.
- Mevcut 16 sohbet kaydı korundu; domain değerleri `OPERATIONS` olarak doğrulandı.
- Backend başlangıcında migration veya uygulama hatası görülmedi.

### Cache arama, güncelleme ve onay

Yerel GIB mock servisiyle yeni, sentetik bir kayıt üretildi. Gerçek dış servis veya LLM sağlayıcısı çağrılmadı. Mevcut kullanıcıların parolaları, rolleri ve politikaları değiştirilmedi; test için ayrı geçici hesaplar kullanıldı.

| Kontrol | Sonuç |
|---|---|
| Reader, maker ve checker girişi | Gerçek SAML → Keycloak → PKCE → RPT akışı başarılı; izinler beklenen şekilde döndü. |
| Ortak cache | ERP çağrısı MISS, aynı isteğin CRM çağrısı HIT; aynı yanıt döndü. |
| Tarayıcıdan arama | Servis ve tam request JSON ile kayıt bulundu. JSON alanlarının sırası değiştirilince de aynı kayıt bulundu. |
| Tarayıcıdan maker güncellemesi | JSON düzenleme, karşılaştırma ve onaya gönderme başarılı. Gönderimden sonra arama formu ve adımlar sıfırlandı. |
| Onay bekleyen talep | Cache içeriği, sürümü ve oluşturulma zamanı değişmedi. |
| Tarayıcıdan farklı checker onayı | Talep onaylandı, içerik uygulandı; karar veren alanında checker username gösterildi. |
| Onay sonrası arama | Mevcut response ve düzenleme alanına güncel içerik yüklendi. |
| İstemciler arası güncel yanıt | ERP, CRM ve PORTAL aynı güncel yanıtı HIT olarak aldı; loglar aynı cache ID'ye bağlandı. |
| Cache süresi ve sürüm | `created_at` değişmedi, TTL 86400 saniye kaldı; sürüm yalnızca 0'dan 1'e yükseldi. |
| Değişiklik olmayan içerik | Tarayıcıda “Kaydedilecek bir değişiklik bulunamadı” uyarısı gösterildi. |
| Reader ekranı | Yalnızca Arama/Görüntüleme adımları açıldı; düzenleme ve Onaylar menüsü gösterilmedi. |
| Reader API yetkileri | Önizleme ve checker talep listesi 403 ile engellendi. |
| Maker API yetkileri | Onay girişimi 403 ile engellendi. |
| Eski cache sürümü | Eski sürümle önizleme oluşturma 409 ile engellendi. |
| Kendi talebine karar verme | Onay/red yetkili checker'ın kendi talebini onaylaması ve reddetmesi API'de 403 ile engellendi. |
| Farklı checker ile red | API üzerinden red başarılı; cache içeriği, sürümü ve zamanı değişmedi. |
| Genel sohbet yaşam döngüsü | `OPERATIONS` sohbeti oluşturma ve sıfırlama canlı API'de başarılı. |

Test izleri:

- Test etiketi: `e2e-20261227-fa1e4f`.
- Cache kaydı: `80217`; cache key, request şablonundaki değerlerin `|` ile birleştirilmesiyle oluştu.
- Onaylanan talep: `913a0886-4271-4c1f-882f-573d79acefba`.
- Reddedilen talep: `246e9306-8ac2-4a79-8ad5-4f4d97d90255`.
- Test bitiminde tarayıcı oturumu kapatıldı. Oluşturulan dört geçici hesabın hem Keycloak hem test IdP kayıtları kaldırıldı. Sentetik cache/log/onay kayıtları denetim izi olarak korundu.

Canlı kontrollerde uygulama hatası bulunmadı. Süresi dolmuş cache, eşzamanlı yarış durumları ve modelin araç seçimi önceki otomatik testlerin kapsamındadır; bu canlı çalışmada bu senaryolar veya gerçek LLM sohbet yanıtı ayrıca denenmedi.

## İlk gerçek LLM kontrolü — 27 Aralık 2026 (relace kısıtıyla)

Önceki canlı kontrolden sonra AI Sohbet ekranından gerçek OpenRouter çağrısı ayrıca denendi. Geçici maker hesabıyla SAML/PKCE/RPT girişi yapıldı ve “Hangi dış servislerin cache kayıtlarını görüntüleyebilirim? Kayıtlı servisleri listeler misin?” mesajı gönderildi.

**Sonuç: Sağlayıcı kısıtı nedeniyle başarılı model yanıtı alınamadı.** Backend'in `z-ai/glm-5.3-flash` modeli, yalnızca `relace`, `allow_fallbacks=false` ayarlarıyla yaptığı çağrı OpenRouter tarafından HTTP 404 ile reddedildi. Arayüz bekleme durumundan çıkarak “Model veya relace sağlayıcısı kullanılamıyor. Başka sağlayıcıya geçiş kapalı.” hata kutusunu gösterdi.

Aynı model, aynı anahtar ve aynı sağlayıcı kısıtıyla tek küçük tanı çağrısı da aynı 404 sonucunu verdi. Sağlayıcının hata mesajı:

```text
No allowed providers are available for the selected model.
... your request's provider.only preference permits only: relace.
```

Hatanın `failed_routing_step` değeri `Filter by Allowed Providers`; OpenRouter'ın döndürdüğü `available_providers` listesinde `relace` bulunmuyor. Modelin varlığı [OpenRouter model uç noktası](https://openrouter.ai/api/v1/models/z-ai/glm-5.3-flash/endpoints) üzerinden ayrıca kontrol edildi.

- Gerçek API isteği yapıldı; başarılı üretim, `list_services` / `find_cache` araç çalıştırması ve modelin editöre yönlendirmesi doğrulanamadı.
- Başka modele veya sağlayıcıya otomatik geçiş yapılmadı; uygulama kodu ve sağlayıcı ayarı değiştirilmedi.
- Sentetik cache `80217` kontrol öncesi ve sonrasında tamamen aynı kaldı: sürüm 1, içerik ve `created_at` değişmedi.
- MSSQL'de başarısız turdan sonra sohbet geçmişinin `[]` kaldığı, `processing_token` ve `processing_until` alanlarının temizlendiği doğrulandı; sohbet kilitli bırakılmadı.
- Tarayıcı oturumu kapatıldı; bu kontrol için oluşturulan geçici maker hesabı Keycloak ve test IdP'den kaldırıldı.

Bu ilk kontrol, yalnızca relace kullanma tercihi nedeniyle tamamlanamadı. Kullanıcının kısıtı kaldırma talebinden sonra yapılan başarılı tekrar kontrolü aşağıdadır.

## Gerçek LLM tekrar kontrolü — 27 Aralık 2026 (başarılı)

GLM 5.3 Flash modeli korundu. `provider.only` ve `provider.order` kaldırıldı; `allow_fallbacks=true`, `require_parameters=true` ayarlandı. OpenRouter aynı modelin gerekli parametrelerini destekleyen sağlayıcılar arasında seçim yapıyor; başka model listesi gönderilmiyor. 404 mesajı da tek sağlayıcıya özgü olmayan yönlendirme hatasını açıklayacak şekilde güncellendi.

Backend güncel JAR ile yeniden başlatıldı; Flyway V16'nın güncel olduğunu doğruladı. Ayrı geçici maker hesabıyla gerçek SAML/PKCE/RPT girişi ve aşağıdaki sohbetler çalıştırıldı:

| Senaryo | Gerçek model sonucu |
|---|---|
| Servisleri listeleme | `list_services` çağrıldı; GIB/MERSIS ve etkin read/update izinleri listelendi. |
| Tam request ile görüntüleme | `find_cache` servis kodu, tam request ve `operation=VIEW` ile çağrıldı; cache `80217` bulundu. Kullanıcı seçene dek ekranda kalındı; kayıt seçilince salt okunur görüntüleme açıldı. |
| Aynı kaydı güncelleme | Aynı sohbet bağlamındaki request korunarak `find_cache` bu kez `operation=UPDATE` ile çağrıldı. Düzenle yönlendirmesi ve kullanıcı seçimi sonrasında mevcut JSON'un yüklendiği editör doğrulandı. |
| MERSIS'e geçiş, eksik request | Model GIB isteğini MERSIS'e taşımadı ve alan uydurmadı; tam request JSON istedi. |
| Eşleşmeyen tam request | `REQUEST_LOG_NOT_FOUND` döndü; sonuç kaydı ve kayıt işlemi üretilmedi. |

MSSQL sohbet geçmişinde gerçek `function_call` / `function_call_output` çiftleri doğrulandı. Yalnızca `list_services` ve `find_cache` kullanıldı. Modelin aldığı kayıt sonucu yalnızca kimlik/sürüm/izin/yönlendirme bilgilerini içeriyor; cache'in response içeriği modele gönderilmiyor.

Eşleşmeyen kayıt için ilk model metninde gereksiz kayıt oluşturma önerisi görüldü. Runtime skill talimatı, bu durumda yalnızca servis kodu ve tam request kontrolüne yönlendirecek şekilde netleştirildi. Backend yeniden paketlenip başlatıldı; yeni sohbetle gerçek model testi tekrarlandı. İkinci yanıtta kayıt oluşturma veya dış servis çağırma önerisi verilmedi; boş `records` ve `recordActions` döndü.

Doğrulama izleri:

- Başarılı tarayıcı sohbeti: `9e89b905-e694-41ed-ab98-d1fdb3b8fd6f`.
- Düzeltilmiş bulunamayan kayıt tekrar testi: `65bc14c5-8ece-48fa-85da-ce7e8df9864d`.
- Cache: `80217`; bu kontrol boyunca içerik, sürüm 1, oluşturulma zamanı ve TTL değişmedi.
- `./gradlew test bootJar` başarılı; talimat düzeltmesinden sonra ilgili model/talimat testleri tekrar çalıştırıldı: 15 test, hata/atlanan yok.
- Test hesabı hem Keycloak hem test IdP'den kaldırıldı; tarayıcı oturumu kapatıldı. Backend ve bağımsız frontend çalışır durumda bırakıldı.

Bu tekrar kontrolü modelin servis listeleme, arama ve editöre yönlendirmesini doğrular. Cache değiştirme ve farklı checker onay/red kontrolleri önceki canlı test bölümünde ayrıca raporlanmıştır; LLM bu işlemleri kendisi gerçekleştirmez.

## Fireworks spot/flex kontrolü — 27 Aralık 2026

Son kullanıcı tercihiyle sağlayıcı `fireworks/spot/flex` olarak sınırlandırıldı. `only` ve `order` bu uç noktayı içeriyor; `allow_fallbacks=false`, `require_parameters=true`. Model `z-ai/glm-5.3-flash` olarak korundu. Bu bölüm önceki otomatik sağlayıcı seçimi ayarının yerini alır.

- OpenRouter model kataloğunda `fireworks/spot/flex` etiketi, `tools`, `tool_choice` ve `reasoning_effort` desteğiyle doğrulandı.
- `OpenRouterAgentModelTest`: 10 test başarılı; her araç döngüsü turundaki sağlayıcı gövdesi ve sabit model kontrol ediliyor. Backend JAR oluşturuldu ve uygulama yeniden başlatıldı.
- Ayrı geçici maker hesabıyla SAML/PKCE/RPT girişi sonrasında `POST /api/v1/agent/chat` üzerinden gerçek model çağrısı yapıldı. “Kayıtlı dış servis kodlarını listeler misin?” isteği HTTP 200 döndü; GIB ve MERSIS ile görüntüleme/güncelleme izinleri listelendi.
- Bu ilk kontrolde yalnızca servis listeleme denendi. Bu sağlayıcıyla arama ve editöre yönlendirme için sonraki uçtan uca kontrol aşağıdadır.
- Test sohbeti silindi; cache `80217` içerik/sürüm/zaman bilgileri değişmedi. Geçici hesap Keycloak ve test IdP'den kaldırıldı. Backend yeni sağlayıcı ayarıyla çalışır durumda bırakıldı.

## Fireworks ile cache ekranları uçtan uca kontrolü — 27 Aralık 2026

`z-ai/glm-5.3-flash`, yalnızca `fireworks/spot/flex`, `allow_fallbacks=false` ayarlarıyla çalışan backend ve gerçek frontend üzerinden kontrol edildi. Yeni geçici maker hesabıyla SAML → Keycloak → PKCE → RPT girişi tamamlandı. Mevcut sentetik GIB cache kaydı `80217` kullanıldı.

| Adım | Sonuç |
|---|---|
| Tam request ile doğal dilden arama | Model `find_cache` aracını `serviceCode=GIB`, `operation=VIEW` ve eksiksiz request JSON ile çağırdı. Doğru cache kaydı bulundu. |
| Kayıt seçimi öncesi | Sohbet ve kayıt düğmesi gösterildi; ekran kendiliğinden değişmedi. |
| Görüntüleme | Kayıt düğmesi seçildiğinde Görüntüleme açıldı. Mevcut response salt okunurdu; doğru sentetik yanıt gösterildi. Yeni response alanı bulunmuyordu. |
| Aynı kaydı güncelleme isteği | Request tekrar verilmeden sohbet bağlamı korundu. Model aynı tam request ile `operation=UPDATE` çağrısı yaptı ve Düzenle adımına yönlendirdi. |
| Editöre geçiş | Kayıt düğmesi seçildiğinde Düzenle açıldı. Mevcut response salt okunur, Yeni response düzenlenebilirdi; iki alan da görüntülemede doğrulanan güncel JSON ile aynıydı. Gerekçe ve önizleme kontrolleri görünürdü. |
| Veri bütünlüğü | Önce/sonra cache karşılaştırması aynı sonucu verdi: içerik, sürüm 1, `created_at` ve TTL değişmedi. Önizleme, onaya gönderme veya cache yazma yapılmadı. |

Kanıt: `ad98b557-cb66-48b4-b225-f2142aa8cb95` sohbetinin MSSQL geçmişinde gerçek iki `find_cache` çağrısı ve sonuçları kontrol edildi. Request alanları ve değerleri korundu; VIEW sonucu `nextStep=Görüntüle`, UPDATE sonucu `nextStep=Düzenle` döndü. Her iki sonuç `cacheId=80217`, `version=1`, `expired=false`, `canUpdate=true` içeriyordu. Response içeriği araç sonucuna eklenmedi; sohbetin işlem kilidi temizlendi.

**Açık UX bulgusu:** Güncelleme yetkisi bulunan maker yalnızca görüntüleme istediğinde, görüntüleme ekranı “Bu kaydı görüntüleyebilirsiniz. Güncelleme yetkiniz bulunmuyor.” metnini gösteriyor. İşlem modu ve yetki kontrolleri doğru; metin görüntüleme niyetiyle yetki yokluğunu karıştırıyor. İlgili yer: `frontend/src/components/CacheEditor.jsx`. Test kapsamı içinde uygulama kodu değiştirilmedi.

Tarayıcı oturumu kapatıldı. Geçici maker hesabı hem Keycloak hem test IdP'den kaldırıldı; sentetik cache ve sohbet kanıtları korundu. Backend ve frontend çalışır durumda bırakıldı.

## Otomatik kontroller

JDK 25, Node.js 24 ve Docker ile depo kökünden:

```sh
./gradlew clean test integrationTest keycloakIntegrationTest bootJar
npm --prefix frontend test
npm --prefix frontend run build
```

- Birim/HTTP/H2 testleri: Araç sözleşmesi, JSON eşleşmesi, hata ve yetki kontrolleri.
- MSSQL testleri: Migration, client bazlı cache ayrımı, log bağlantıları, sürüm kontrolü ve transaction geri alma.
- Keycloak testleri: İzole realm üzerinde gerçek RPT üretimi ve backend izin kontrolleri.
- Frontend testleri: Sohbet, kayıt seçimi, salt okunur kullanım, düzenleme, karşılaştırma ve onaya gönderme.

## İşlevsel kabul senaryoları

| Senaryo | Beklenen davranış |
|---|---|
| Keycloak giriş ve RPT | Kullanıcı bilgisi ve ortak izinler backend'den alınır. |
| Servis listesi | Agent yalnızca `list_services` ve `find_cache` araçlarını kullanır. |
| Tam request ile arama | Client kodu, servis kodu ve tüm JSON alanları eşleştirilir; seçilen client/servis kapsamındaki en güncel logun cache bağlantısı kullanılır. |
| Servisler arası geçiş | Aynı genel sohbet farklı kayıtlı servislerde kullanılabilir. |
| Kayıt seçimi | Kullanıcı kayıt düğmesini seçmeden editör açılmaz. |
| Salt okunur erişim | Yeni response, gerekçe ve onaya gönderme kontrolleri kapalıdır. |
| Düzenleme | Mevcut JSON aynen yüklenir; boş alanlara veya listelere örnek veri eklenmez. |
| Önizleme | Yeni/eklenen değerler yeşil, kaldırılan/eski değerler kırmızı gösterilir. |
| Değişiklik yapılmaması | Uyarı gösterilir; önizleme veya onay talebi oluşturulmaz. |
| Onaya gönderme | Asıl cache değişmez; talep oluşturulur. |
| Checker kararı | İzin ve sahiplik doğrulanır; kişi kendi talebine karar veremez. |
| Onaylanan güncelleme | Yalnızca seçili client’ın cache içeriği değişir; diğer client’lar ve mevcut TTL korunur. |
| Eski sohbetlerin geçişi | V16 desteklenmeyen alanları genel sohbete taşır; sahiplik, geçmiş ve süre korunur. |
| İzin değişikliği | Önceki çalışma alanı temizlenir; gecikmiş yanıtlar uygulanmaz. |

## Canlı ortam kontrolü

Uygulamadan yeni giriş başlatın; read yetkili hesapla arama ve görüntüleme, maker ile değişiklik talebi, farklı checker ile onay/red akışını deneyin. Geçerli/süresi dolmuş cache ve servisler arası geçiş durumlarını ayrı kontrol edin. Canlı kontrol yapılmadan yalnızca otomatik test sonucuna dayanarak tarayıcı akışının doğrulandığını varsaymayın.


## Client bazlı cache ayrımı — 31 Aralık 2026

Bu bölüm önceki tarihli paylaşılan cache davranışının yerini alır. Değişiklikler `/Users/anilusul/Repos/cacher` projesine uygulandı. Cache kimliği `(service_usage_id, cache_key)` çiftidir; client kodu anahtar metnine eklenmez. Arama, AI araç sözleşmesi, editör, onay bağlamı ve test veri üreticisi buna göre güncellendi. Önceki görüntüleme modu/izin mesajı UX bulgusu da düzeltildi.

### Otomatik doğrulama

Aynı kaynakların izole çalışma kopyasında 646 test başarılı: 222 backend birim/HTTP/H2, 130 gerçek MSSQL, 4 gerçek Keycloak RPT ve 290 frontend testi. Hata ve atlanan test yok. `checkTestDataGenerator`, backend `bootJar` ve bağımsız frontend üretim derlemesi başarılı. Test edilmiş kaynaklar ve ayrı derlemeler hedef projeye aktarıldı; `git diff --check` başarılı.

### Canlı doğrulama

Yerel GIB mock servisi, gerçek MSSQL, Keycloak ve test kimlik sağlayıcısı kullanıldı. Geçici reader, maker ve checker hesaplarıyla SAML → PKCE → RPT girişi tamamlandı.

| Kontrol | Sonuç |
|---|---|
| Aynı request, üç client | ERP/CRM/PORTAL için ilk çağrı MISS, tekrarı HIT. |
| Anahtar ve kayıt ayrımı | Üç kaydın anahtarı `89999990001` + `|` + `6`; usage ID’leri sırasıyla 11/12/13, cache ID’leri 90217/90218/90219. |
| Log ilişkileri | Başka client’ın cache kaydına bağlanan log sayısı 0. |
| Client belirtilmemesi | Arama HTTP 400 döndü. |
| Yetki ve onay | Reader önizlemesi ve maker’ın kendi talebini onaylaması HTTP 403 döndü. Gönderme sırasında cache değişmedi; farklı checker onayladı. |
| Güncelleme izolasyonu | Onay yalnızca ERP içeriğini/sürümünü değiştirdi. CRM/PORTAL aynı kaldı. Tüm kayıtlarda created_at ve TTL korundu. |
| Gerçek LLM | GLM 5.3 Flash / fireworks/spot/flex üzerinden ERP VIEW ve CRM UPDATE istekleri doğru client cache kaydını ve doğru kayıt eylemini döndürdü. |
| Tarayıcı | Yeni proje frontend’inde Client dropdown görüldü. Aynı GIB request ERP ve CRM seçilerek sorgulandı; editörde ilgili client ve bağımsız güncel içerikler doğrulandı. |

### Son veri durumu

Eski 2005 request_log ve 101 response_cache kaydı taşınmadan silindi. Canlı kontrolde üretilen kayıtlar da test sonunda backend durdurularak aynı bakım scriptiyle temizlendi. Son doğrulama: request_log **0**, response_cache **0**. Identity sayaçları sıfırlanmadı. Tanımlar ve onay audit geçmişi korundu; bekleyen cache içerik talepleri STALE durumuna alındı. Geçici test kullanıcıları ve test sohbetleri kaldırıldı.

V17 yalnızca onay bağlamı kolonlarını ve sorgu indekslerini ekledi; başarılı olarak uygulandı. Otomatik veri silen migration eklenmedi. Kullanıcı token’ına client yetkisi ekleme ve kullanıcıya göre client kısıtlama ayrı aşamadır; mevcut RPT işlem izinleri korundu.
