# Süresi dolan cache kayıtlarının temizlenmesi

`CacheCleanupScheduler` uygulama açıkken periyodik çalışır. Varsayılan ayarlar:

```yaml
cacher:
  cleanup:
    enabled: true
    initial-delay: 1m
    fixed-delay: 30d
    batch-size: 500
    max-batches-per-usage: 20
```

İlk çalışma uygulama açıldıktan bir dakika sonradır. Sonraki çalışma, önceki çalışma tamamlandıktan 30 gün sonra başlar. İşi kapatmak için `enabled: false` kullanın.

Geçerlilik sonu `response_cache.created_at + service_usage.retention_interval_duration` şeklinde, UTC ve saniye cinsinden hesaplanır. Buradaki kullanım tanımı kaydın kendi client/servis çiftine ait `response_cache.service_usage_id` bağlantısıdır. Başka client’ın süresi bu kaydı etkilemez. Son kullanma zamanı çalışmanın başlangıcına eşit veya daha eski olan kayıtlar silinir. Süresi geçmiş yanıtlar, scheduler henüz silmemiş olsa da istek sırasında cache’ten dönülmez.

- Pozitif TTL için yalnızca süresi dolan kayıtlar temizlenir.
- TTL null, sıfır veya negatifse cache yeniden kullanımı zaten kapalıdır; bu kullanıma ait kayıtlar temizlenir.
- `created_at` boş kayıtlar geçerli kabul edilmediği için temizlenir.
- Servis kullanım tanımları silinmez. TTL’nin güncellenmesi mevcut kayıtların geçerliliğine de yansır.

Servis kullanım kimlikleri 100’lük sayfalarla taranır. Her kullanım için en fazla 20 × 500 cache kaydı bir çalışmada silinir; kalanlar sonraki çalışmada ele alınır. Gövdeler belleğe yüklenmez, silme kimlikler üzerinden yapılır. Batch boyutu SQL Server parametre sınırının altında kalacak şekilde 1–1000 ile sınırlıdır.

Her parti ayrı, en fazla 30 saniyelik transaction’dır:

1. İstek/yenilemeyle aynı sırada önce `external_service`, ardından `service_usage` satır kilidi alınır.
2. Güncel TTL ile silinecek kimlikler seçilir.
3. Bu kayıtları gösteren `request_log.response_cache_id` alanları null yapılır ve log version’ları artırılır.
4. Cache kayıtları topluca silinir.

**Request log kayıtları ve içerikleri korunur.** Log bağlantısını boşaltma ve cache silme birlikte commit edilir; silme başarısızsa ikisi de rollback olur. Kilit, uygulamanın eşzamanlı cache yenilemesini ve birden fazla instance’ın aynı kaydı silmesini koordine eder. Her instance scheduler’ı çalıştırabilir; tek instance liderliği uygulanmamıştır.

Başarılı silme adedi ve hatalar uygulama loguna yazılır. Bir kullanımın temizliği başarısızsa diğer kullanımlara devam edilir; başarısız kullanım sonraki periyotta tekrar denenir. Veritabanına hiç erişilemiyorsa çalışma hata loguyla sonlanır, sonraki periyot devam eder.

## Şema değişikliği

`retention_cycle_period` entity’den kaldırılmıştır. Uygulanmış migration checksum’ını bozmamak için V1 değişmeden kalır. **V2__remove_retention_cycle_period.sql** mevcut veritabanından sütunu kaldırır ve `(service_usage_id, created_at, id)` indeksi ekler. V1 ve V2 ayrı alternatif şemalar değildir; sırasıyla uygulanır. `hour` alanı değiştirilmedi.

Testler süre sınırını, taze kaydın korunmasını, log FK bağlantılarının boşaltılmasını, parti sınırlarını, null/sıfır TTL’yi, eşzamanlı yenilemeyi ve MSSQL’de silme hatası sonrası rollback’i kapsar.

Doğrulama: 21 birim/H2 testi ve 17 gerçek MSSQL entegrasyon testi (toplam 38) geçti. Yerel veritabanına V2 uygulandı; scheduler otomatik tetiklendi ve süresi dolmuş kayıt bulunmadığı için 0 silme raporladı. Kontrol amacıyla açılan uygulama daha sonra durduruldu; normal uygulama başlatıldığında varsayılan zamanlama devreye girer.
