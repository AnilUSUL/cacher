package com.example.cacher.service;
import com.example.cacher.client.ExternalServiceClient;
import com.example.cacher.dto.*;
import com.example.cacher.entity.*;
import com.example.cacher.exception.ProxyException;
import com.example.cacher.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
@Service
public class CachedInvocationService {
    private final ServiceUsageRepository usages;
    private final ExternalServiceRepository services;
    private final ResponseCacheRepository cache;
    private final RequestLogRepository logs;
    private final CachePatternService patterns;
    private final ExternalServiceClient client;
    private final Clock clock;
    public CachedInvocationService(ServiceUsageRepository usages, ExternalServiceRepository services, ResponseCacheRepository cache,
            CachePatternService patterns, ExternalServiceClient client, Clock clock, RequestLogRepository logs) {
        this.logs = logs; this.usages = usages; this.services = services; this.cache = cache; this.patterns = patterns; this.client = client; this.clock = clock;
    }
    // A database row lock also coordinates multiple application instances.
    // Shared service lock is acquired BEFORE usage locks, also by the cleanup path.
    @Transactional(timeout = 60)
    public ProxyResponse invoke(Long clientId, String serviceCode, ProxyRequest request, RequestLogId logId) {
        ExternalService externalService = services.findLockedByCode(serviceCode).orElseThrow(() ->
            new ProxyException(HttpStatus.NOT_FOUND, "SERVICE_NOT_FOUND", "Dış servis tanımı bulunamadı."));
        ServiceUsage usage = usages.findLockedUsage(serviceCode, clientId, clock.instant()).orElseThrow(() ->
            new ProxyException(HttpStatus.NOT_FOUND, "SERVICE_NOT_FOUND", "Servis veya cache süresi tanımı bulunamadı."));
        String url = usage.getExternalService().getUrl();
        var rules = patterns.load(usage.getId());
        if (!rules.cacheEnabled()) return client.call(url, request.body().toString());
        String key;
        try {
            key = patterns.key(rules, request.body());
        } catch (ProxyException ex) {
            if (!ex.getCode().equals("REQUEST_PATTERN_MISMATCH")) throw ex;
            // Unusable request fields bypass both cache lookup and response caching/validation.
            return client.call(url, request.body().toString());
        }
        ResponseCache entry = cache.findExactKey(key, externalService.getId()).orElse(null);
        // An existing response has one shared lifetime, regardless of the reading client.
        ServiceUsage retentionOwner = entry == null ? usage : entry.getServiceUsage();
        long ttl = retentionOwner.getRetentionIntervalDuration() == null ? 0 : retentionOwner.getRetentionIntervalDuration();
        if (entry != null && ttl > 0 && entry.getCreatedAt() != null
                && entry.getCreatedAt().plusSeconds(ttl).isAfter(clock.instant())
                && patterns.reusable(rules, entry.getResponseContent())) {
            linkLog(logId, entry);
            return new ProxyResponse(entry.getResponseContent(), 200, entry.getContentType(), true);
        }
        ProxyResponse response = client.call(url, request.body().toString());
        if (response.statusCode() != 200) return response;
        if (!patterns.accepts(rules, response.content())) return response;
        if (entry == null) entry = new ResponseCache(key, usage);
        entry.replace(response.content(), response.contentType(), clock.instant(), usage);
        cache.saveAndFlush(entry);
        linkLog(logId, entry);
        return response;
    }
    private void linkLog(RequestLogId logId, ResponseCache entry) {
        RequestLog log = logs.findById(logId).orElseThrow(() ->
            new IllegalStateException("Request log not found: " + logId.getId()));
        log.linkResponse(entry, clock.instant());
    }
}
