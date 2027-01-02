# Wizard

Sidebar → **Wizard** üzerinden uçtan uca cache tanımı hazırlanır:

1. **Client:** Mevcut tanımı seç ile Client seçilir veya Yeni tanım ile Code/Name girilir. Tabloda + ve Düzenle yoktur.
2. **Dış Servis:** Mevcut tanımı seç ile servis seçilir veya Yeni tanım ile Code/Name/URL girilir. Tabloda + ve Düzenle yoktur.
3. **Bayatlama:** Seçilen Client ve servis için tanım varsa seçilir ve yalnızca güncellenebilir. Tanım yoksa **Yeni tanım hazırla** ile cache süresi ve timeout değerleri girilir. Bu adımda +, silme ve Mevcut/Yeni tanım seçenekleri yoktur. Yeni Client veya servis hazırlanmışsa henüz ilişkili bayatlama tanımı bulunmadığından yeni tanım formu açılır. Cache süresi saniyedir; 0 cache kullanımını kapatır.
4. **İstek Şablonu:** Mevcut şablonlar doğrudan listelenir; seçilebilir veya düzenlenebilir. Devam etmek için bir şablon seçilmelidir. Şablon yoksa Yeni tanım hazırla ile Item Path girilir. Örnek: `kimlikTipi + kimlikNo`.
5. **Yanıt Şablonu:** Mevcut şablonlar doğrudan listelenir; seçilebilir veya düzenlenebilir. Devam etmek için bir şablon seçilmelidir. Şablon yoksa Yeni tanım hazırla ile Item Path ve sıfır/birden çok Item Path Value girilir. Birden çok alan `+`, bu alanların beklenen değerleri `|` ile ayrılır. Değer satırları alternatif eşleşmelerdir; boş liste yalnızca alan kontrolü anlamına gelir.
6. **Özet ve Onaya Gönder:** Beş seçim ve tüm bekleyen ekleme/güncelleme işlemleri gösterilir. Güncellemelerde mevcut ve yeni değerler karşılaştırılır; eklenecek/güncellenecek kayıtlar yeşil gösterilir. Gözden geçir ile ilgili adıma dönülebilir. Yalnızca bu adımda **Onaya gönder** vardır.

İlk beş adım yalnızca tarayıcı belleğinde taslak hazırlar; hiçbir POST/PUT/DELETE göndermez. Client ve Dış Servis adımlarında Mevcut tanımı seç / Yeni tanım seçenekleri bulunur; mevcut kayıtlar düzenlenmez. Aşağıdaki ekleme ve düzenleme kontrolleri Bayatlama, İstek Şablonu ve Yanıt Şablonu adımlarında bulunur:

- Request ve Response tablolarında **+** bulunmaz. Seçilen Client/servis için her türden yalnızca bir şablon kullanılabilir. **Yeni tanım hazırla** yalnızca tanım yoksa, açıklayıcı mesajla birlikte tablo sınırları içinde gösterilir. Mevcut şablon veya yeni bir taslak varken ikinci tanım hazırlanamaz. **Düzenle** mevcut satırı açar. **Tamam** yalnızca taslağa alır, veritabanına yazmaz; **Vazgeç** açık editörü kapatır. Açık editör tamamlanmadan veya iptal edilmeden başka adıma geçilmez.
- Bayatlama listesi yüklenemezse yeni tanım hazırlama açılmaz. Mevcut tanım bulunmadığı doğrulanmalıdır. Yeni hazırlanan bayatlama taslağı otomatik seçilir.
- Wizard tablolarında kayıt kaldırma veya silme işlemi bulunmaz. İstek ve Yanıt adımlarının her birinde en az bir şablon seçilmiş olmalıdır. Mevcut tek şablon seçilir ve gerekiyorsa güncellenir; tanım yoksa yeni şablon hazırlanır ve otomatik seçilir. Mevcut bir satırı düzenlemek, seçilmemiş satırı otomatik seçmez.
- İstek/Yanıt adımlarında Mevcut/Yeni tanım modu seçilmez: mevcut liste açılır. Yeni hazırlanan bayatlama için ilişkili şablon olamayacağından doğrudan yeni şablon formu gösterilir.
- **Geri al** mevcut satırın bekleyen güncellemesini iptal eder ve veritabanından alınan halini geri getirir; satır ve seçim korunur. Yeni hazırlanan şablon düzenlenebilir; satırı kaldıran bir işlem sunulmaz.
- Birden çok satırda işlem hazırlanabilir; her adımda en fazla 100 bekleyen işlem vardır. Filtre/sayfa değiştirildiğinde ve liste yenilendiğinde taslaklar, ilk alınan sürümleriyle korunur. Taslak satırlar listenin başında gösterilir.

Düzenlenmemiş mevcut tanımlar değişmeden kullanılır. Yeni şablon yalnızca tanım yoksa oluşturulur. Yeni şablonlarda `pattern_order=1` kullanılır; mevcut şablonun diğer ayarları korunur. Bayatlama süresinin değişmesi bu kullanıma bağlı cache kayıtlarının geçerliliğini de etkiler.

Üst adımda farklı bir Client/servis seçilirse bağımlı bayatlama ve şablon seçimleri temizlenir; farklı bayatlama seçilirse şablon seçimleri temizlenir. Bağımlı adımlarda bekleyen tablo işlemleri varsa temizlenmeden önce kullanıcıdan onay istenir. Aynı seçili satırın alanlarını düzenlemek alt seçimleri bozmaz. Yeni Client/servis tanımı seçildiğinde bağlı adımlar yeni tanım olarak hazırlanır. Yeni bayatlama tanımında da İstek ve Yanıt adımları yeni tanım olarak hazırlanır. Listeler 25 kayıtlık sayfalarla sunulur. Client/servis listelerinde Code filtresi vardır; diğer listeler seçilen Client/servise göre otomatik filtrelenir.

Menü değiştirirken veya çıkış yaparken kaydedilmemiş taslak için uyarı gösterilir. Sekme kapatma/yenilemede tarayıcının standart uyarısı kullanılır. Keycloak token yenilemesinde mevcut adım, seçimler, bekleyen işlemler ve açık editör bellekte korunur. İzinler yeniden doğrulanırken çalışma alanı gizlenir ve etkileşime kapatılır; geçici doğrulama hatasından sonra **Tekrar dene** ile aynı taslağa dönülür. Kullanıcı kimliği veya yetkiler gerçekten değişirse taslak temizlenir. Taslak kalıcı olarak saklanmaz; oturumun sona ermesi veya sayfanın tamamen yenilenmesi taslağı temizler. Talep başarıyla gönderildikten sonra **Yeni cache tanımı** temiz bir akış açar.

Tüm adımlarda mevcut tanımlar seçilmiş ve bekleyen ekleme veya güncelleme kalmamışsa **Özet ve Onaya Gönder** ekranında “Oluşturmak istediğiniz tanım zaten mevcuttur, değişiklik yaparak tekrar deneyiniz” mesajı gösterilir. **Onaya gönder** devre dışıdır ve kayıt isteği gönderilmez. Düzenlemeleri geri almak da bu duruma döndürür; bir adımda değişiklik hazırlanınca onaya gönderme yeniden açılır.

## Onay ve backend

- `POST /api/v1/agent/cache-wizard`: `operationId` UUID ve `client`, `externalService`, `usage`, `requestPattern`, `responsePattern` seçimlerini alır. Seçimler yalnızca `existing: {id, version}`, `create: {...}` veya `draftKey` içerir. `changes` ile ekleme/güncelleme taslakları gönderilebilir. Yeni Wizard taleplerinde dolu `requestPatternDeletions` veya `responsePatternDeletions` listeleri **400 WIZARD_DELETION_NOT_ALLOWED** ile reddedilir. Request ve Response seçimlerinden biri eksikse istek 400 ile reddedilir; onay talebi oluşturulmaz.
- Son adım tanımları doğrudan yazmaz; **tek bir CACHE_WIZARD onay talebi** oluşturur. Yanıt **202 Accepted** ve `{operationId, requestId, status, operationType}` şeklindedir. Aynı işlem kimliği ve gövde tekrar gönderildiğinde mevcut talep döner; farklı gövde 409 olur.
- `GET /api/v1/agent/cache-wizard/{operationId}` talebi gönderen kullanıcının mevcut talep durumunu döndürür. Eski doğrudan kayıt API’sindeki tanım ID’leri dönmez.
- İşlem Tipi kolonu **Wizard** gösterir. Checker talebin önceki ve önerilen tanımlarını karşılaştırır. Kendi talebine karar verilemez.
- Checker onayında tüm bağımlı kayıtlar kilitlenir; kayıt sürümleri ve içerikleri tekrar kontrol edilir. İlişkiler, tek Request/Yanıt şablonu, alan yolları, değerler ve mevcut kayıtların kullanım kısıtları yeniden doğrulanır. Hata olursa hiçbir tanım değişikliği uygulanmaz. Başarılı onayda tüm değişiklikler ve onay durumu aynı transaction içinde kaydedilir.
- Bir tanım veya bağımlılığı onay beklerken değişmişse 409 döner. Güncel bilgilerle yeni talep hazırlanır; eski talep reddedilebilir. Talep reddedildiğinde veya süresi dolduğunda tanımlara dokunulmaz.
- Maker için `cache-records:read` + `update`, checker için ayrıca `approve` veya `reject` gerekir. Yeni Keycloak resource/scope gerekmez.
- **V14** migration `cache_change.operation_type` ve `definition_payload` alanlarını ekler. Tanım taleplerinin cache ID’si yoktur. Önceki cache talepleri korunur. V13 işlem makbuzu onay sırasında bütün Wizard değişiklikleriyle birlikte yazılır; istemcinin işlem sonucu sorgusu V14 talep kaydını okur.

Bağlantı kesilirse UI taslağı kilitler. **Talep sonucunu kontrol et** GET çağırır; **Aynı işlemi tekrar gönder** aynı operationId/gövdeyi kullanır. Otomatik yazma tekrarı yoktur. Talepleri Onaylar ekranında izleyebilirsiniz.
