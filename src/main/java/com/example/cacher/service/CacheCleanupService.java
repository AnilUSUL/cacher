package com.example.cacher.service;

import com.example.cacher.config.CacheCleanupProperties;
import com.example.cacher.repository.ServiceUsageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import java.time.Clock;

@Service
public class CacheCleanupService {
    private static final Logger log = LoggerFactory.getLogger(CacheCleanupService.class);
    private final ServiceUsageRepository usages;
    private final CacheCleanupBatchService batches;
    private final CacheCleanupProperties properties;
    private final Clock clock;

    public CacheCleanupService(ServiceUsageRepository usages, CacheCleanupBatchService batches,
            CacheCleanupProperties properties, Clock clock) {
        this.usages = usages;
        this.batches = batches;
        this.properties = properties;
        this.clock = clock;
    }

    public long cleanupExpired() {
        long afterId = 0;
        long deleted = 0;
        var now = clock.instant();
        while (true) {
            var ids = usages.findIdsAfter(afterId, PageRequest.of(0, 100));
            if (ids.isEmpty()) return deleted;
            for (Long usageId : ids) {
                try {
                    for (int i = 0; i < properties.maxBatchesPerUsage(); i++) {
                        int count = batches.deleteBatch(usageId, now);
                        deleted += count;
                        if (count < properties.batchSize()) break;
                    }
                } catch (RuntimeException ex) {
                    log.error("Cache cleanup failed for service usage {}; retry on next run", usageId, ex);
                }
            }
            afterId = ids.getLast();
        }
    }
}
