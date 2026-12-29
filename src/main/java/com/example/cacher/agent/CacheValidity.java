package com.example.cacher.agent;

import com.example.cacher.entity.ResponseCache;
import java.time.Duration;
import java.time.Instant;

final class CacheValidity {
    static final String EXPIRED_MESSAGE = "Cache kaydının geçerlilik süresi dolmuş. Bu kayıt yalnızca görüntülenebilir; düzenlenemez veya onaya gönderilemez. Harici servis üzerinden yeni bir yanıt alındıktan sonra yeniden sorgulayın.";

    private CacheValidity() {}

    static boolean expired(ResponseCache cache, Instant now) {
        Long ttl = cache.getServiceUsage().getRetentionIntervalDuration();
        return ttl == null || ttl <= 0 || cache.getCreatedAt() == null
                || Duration.between(cache.getCreatedAt(), now).compareTo(Duration.ofSeconds(ttl)) >= 0;
    }
}
