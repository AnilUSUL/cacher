# Tanım tablolarında çoklu silme

Bayatlama, İstek Şablonu ve Yanıt Şablonu tablolarında güncelleme yetkisi olan kullanıcılar satırların solundaki kutuları işaretleyebilir. Başlıktaki kutu yalnızca mevcut sayfadaki kayıtları seçer; filtre veya sayfa yenilendiğinde seçim temizlenir.

Seçilenleri sil, seçilen kayıt sayısıyla onay ister. Onaydan sonra mevcut sürümlü DELETE API’leri sırayla çağrılır. Backend’in yetki, sürüm ve ilişki kontrolleri aynen uygulanır. Tek bir kayıt silmek için de satırın kutusu seçilip Seçilenleri sil kullanılır; satır içi Sil butonu bulunmaz. Yeni backend endpointi veya migration gerekmez.

- İşlem tüm kayıtlar için tek transaction değildir. Başarılı silmeler kalıcıdır; silinemeyen kayıtlar korunur. Sonuç bilgi kutusunda silinen kayıt sayısı ve başarısız kayıtların kod/ID bilgileriyle nedenleri gösterilir.
- Bayatlama tanımlarında kullanılan client/servisler, cache veya kurallarla ilişkili bayatlama tanımları silinemez. İstek şablonu silme yalnızca seçilen kuralı kaldırır. Yanıt şablonu silme bağlı Item Path Value değerlerini de kaldırır; bu bilgi onayda gösterilir.
- Ağ hatası veya 5xx nedeniyle sonuç belirsizse kalan silmeler durdurulur; yazma isteği otomatik tekrarlanmaz. Listeyi yenileyerek sonucu kontrol etmek gerekir. 401/403 durumunda da kalan silmelere devam edilmez.
- Düzenleme sırasında çoklu silme kapalıdır. Silme sürerken seçim, filtreleme, diğer yazma işlemleri ve uygulama içi menü/çıkış işlemleri kilitlenir.
