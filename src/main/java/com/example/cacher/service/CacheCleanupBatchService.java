package com.example.cacher.service;

import com.example.cacher.config.CacheCleanupProperties;
import com.example.cacher.repository.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;

@Service
public class CacheCleanupBatchService {
    private final ServiceUsageRepository usages;
    private final ExternalServiceRepository services;
    private final ResponseCacheRepository caches;
    private final RequestLogRepository logs;
    private final CacheCleanupProperties properties;

    public CacheCleanupBatchService(ServiceUsageRepository usages, ExternalServiceRepository services, ResponseCacheRepository caches,
            RequestLogRepository logs, CacheCleanupProperties properties) {
        this.usages = usages;
        this.services = services;
        this.caches = caches;
        this.logs = logs;
        this.properties = properties;
    }

    @Transactional(timeout = 30)
    public int deleteBatch(Long usageId, Instant now) {
        // Use the same lock order as invocation: external service, then usage.
        Long externalServiceId = usages.findExternalServiceId(usageId).orElse(null);
        if (externalServiceId == null || services.findLockedById(externalServiceId).isEmpty()) return 0;
        var usage = usages.findLockedById(usageId).orElse(null);
        if (usage == null || !usage.getExternalService().getId().equals(externalServiceId)) return 0;
        Long ttl = usage.getRetentionIntervalDuration();
        boolean expireAll = ttl == null || ttl <= 0;
        // Saturate pathological TTL values instead of overflowing Instant arithmetic.
        long secondsSinceSqlEpoch = Math.max(0, java.time.Duration.between(
            Instant.parse("0001-01-01T00:00:00Z"), now).getSeconds());
        long safeTtl = expireAll ? 0 : Math.min(ttl, secondsSinceSqlEpoch);
        Instant cutoff = expireAll ? now : now.minusSeconds(safeTtl);
        var ids = caches.findExpiredIds(usageId, expireAll, cutoff, PageRequest.of(0, properties.batchSize()));
        if (ids.isEmpty()) return 0;
        // Both operations commit together. Request history survives cache eviction.
        logs.detachCacheReferences(ids);
        return caches.deleteExpiredIds(ids);
    }
}
