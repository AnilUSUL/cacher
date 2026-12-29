package com.example.cacher.scheduler;

import com.example.cacher.service.CacheCleanupService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "cacher.cleanup.enabled", havingValue = "true", matchIfMissing = true)
public class CacheCleanupScheduler {
    private static final Logger log = LoggerFactory.getLogger(CacheCleanupScheduler.class);
    private final CacheCleanupService service;
    public CacheCleanupScheduler(CacheCleanupService service) { this.service = service; }

    @Scheduled(fixedDelayString = "${cacher.cleanup.fixed-delay:30d}",
        initialDelayString = "${cacher.cleanup.initial-delay:1m}")
    public void cleanup() {
        try {
            long deleted = service.cleanupExpired();
            log.info("Expired cache cleanup completed: {} rows deleted", deleted);
        } catch (RuntimeException ex) {
            log.error("Cache cleanup failed; retry on next scheduled run", ex);
        }
    }
}
