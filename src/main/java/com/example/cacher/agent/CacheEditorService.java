package com.example.cacher.agent;

import com.example.cacher.entity.ResponseCache;
import com.example.cacher.agent.security.AgentAuthorization;
import com.example.cacher.exception.ProxyException;
import com.example.cacher.repository.*;
import com.example.cacher.service.CacheKeyService;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.*;
import java.time.*;
import java.util.*;

@Service
public class CacheEditorService {
    private final ResponseCacheRepository caches;
    private final ExternalServiceRepository services;
    private final ServiceUsageRepository usages;
    private final CacheChangeRepository changes;
    private final RequestLogRepository logs;
    private final CacheKeyService keys;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final AgentAuthorization authorization;
    private final ClientSystemRepository clients;
    public CacheEditorService(ResponseCacheRepository caches, ExternalServiceRepository services,
            ServiceUsageRepository usages, CacheChangeRepository changes, RequestLogRepository logs, CacheKeyService keys, ObjectMapper mapper, Clock clock,
            AgentAuthorization authorization, ClientSystemRepository clients) {
        this.caches=caches; this.services=services; this.usages=usages; this.changes=changes;
        this.logs=logs; this.keys=keys; this.mapper=mapper; this.clock=clock;
        this.authorization=authorization;
        this.clients=clients;
    }
    public record CacheView(long id, long version, String serviceCode, String content, String contentType,
                            Instant createdAt, Long ttlSeconds, boolean expired, String clientCode, long serviceUsageId) {}
    public record Preview(String id, long cacheId, String actor, String reason, String beforeContent,
                          String afterContent, Instant expiresAt, Instant appliedAt) {}

    @Transactional(readOnly=true)
    public List<String> serviceCodes() { authorization.requireRead(); return services.findAll().stream().map(s -> s.getCode()).filter(code -> code != null && !code.isBlank()).sorted().toList(); }

    @Transactional(readOnly=true)
    public List<String> clientCodes() { authorization.requireRead(); return clients.findAll().stream().map(c -> c.getCode()).filter(code -> code != null && !code.isBlank()).sorted().toList(); }

    @Transactional(readOnly=true)
    public CacheView find(String clientCode, String serviceCode, String requestContent) {
        if (clientCode == null || clientCode.isBlank() || serviceCode == null || serviceCode.isBlank() || requestContent == null || requestContent.isBlank() || requestContent.length()>100_000)
            throw error(HttpStatus.BAD_REQUEST, "INVALID_LOOKUP", "Client kodu, servis kodu ve tam request content (en fazla 100.000 karakter JSON) gerekli.");
        authorization.requireRead();
        String expected;
        try {
            JsonNode body=mapper.readerFor(JsonNode.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readValue(requestContent);
            if (body==null || body.isNull()) throw new IllegalArgumentException();
            expected=keys.canonicalContent(body);
        } catch (IllegalArgumentException | tools.jackson.core.JacksonException e) {
            throw error(HttpStatus.BAD_REQUEST,"INVALID_LOOKUP","Request content tek ve geçerli, null olmayan bir JSON olmalı.");
        }
        var client=clients.findByCode(clientCode).orElseThrow(() -> error(HttpStatus.NOT_FOUND,"CLIENT_NOT_FOUND","Client bulunamadı."));
        return findLatest(client.getCode(), serviceCode, content -> matchesContent(content, expected));
    }

    private CacheView findLatest(String clientCode, String serviceCode, java.util.function.Predicate<String> matches) {
        var service = services.findByCode(serviceCode).orElseThrow(() -> error(HttpStatus.NOT_FOUND,"SERVICE_NOT_FOUND","Servis bulunamadı."));
        // Bound each fetch while preserving newest-first ordering across pages.
        org.springframework.data.domain.Pageable page=PageRequest.of(0,100);
        while (true) {
            var slice=logs.findByClientSystemCodeAndExternalServiceCodeOrderByQueryDateDescIdDesc(clientCode,service.getCode(),page);
            for (var log:slice) {
                if (!matches.test(log.getRequestContent())) continue;
                var cache=log.getResponseCache();
                if (cache==null) throw error(HttpStatus.NOT_FOUND,"CACHE_NOT_FOUND","En güncel istek kaydına bağlı cache bulunamadı veya temizlenmiş.");
                if (!service.getCode().equals(cache.getServiceUsage().getExternalService().getCode()))
                    throw error(HttpStatus.CONFLICT,"CACHE_SERVICE_MISMATCH","İstek kaydının cache bağlantısı farklı bir servise ait.");
                if (!clientCode.equals(cache.getServiceUsage().getClientSystem().getCode()))
                    throw error(HttpStatus.CONFLICT,"CACHE_CLIENT_MISMATCH","İstek kaydının cache bağlantısı farklı bir client'a ait.");
                return view(cache);
            }
            if (!slice.hasNext()) break;
            page=slice.nextPageable();
        }
        throw error(HttpStatus.NOT_FOUND,"REQUEST_LOG_NOT_FOUND","Bu servis ve arama bilgileri için istek kaydı bulunamadı.");
    }
    private boolean matchesContent(String content,String expected) {
        if (content==null) return false;
        try {
            JsonNode body=mapper.readerFor(JsonNode.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readValue(content);
            return body!=null && !body.isNull() && keys.canonicalContent(body).equals(expected);
        } catch (IllegalArgumentException | tools.jackson.core.JacksonException e) { return false; }
    }
    @Transactional(readOnly=true)
    public CacheView get(long id) { authorization.requireRead(); return view(load(id)); }

    @Transactional
    public Preview preview(long cacheId, long expectedVersion, String newResponse, String reason, String actor) {
        authorization.requireUpdate();
        if (newResponse == null || newResponse.length() > 100_000 || reason == null || reason.isBlank() || reason.length() > 1000)
            throw error(HttpStatus.BAD_REQUEST,"INVALID_CHANGE","Geçerli JSON (en fazla 100.000 karakter) ve gerekçe gerekli.");
        try {
            JsonNode parsed = mapper.readerFor(JsonNode.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readValue(newResponse);
            if (parsed == null || parsed.isNull()) throw new IllegalArgumentException();
        } catch (Exception e) { throw error(HttpStatus.BAD_REQUEST,"INVALID_JSON","Yeni response tek ve geçerli bir JSON olmalı."); }
        var owner = authorization.requireActor(actor);
        var cache = load(cacheId);
        if (CacheValidity.expired(cache, clock.instant()))
            throw error(HttpStatus.CONFLICT,"CACHE_EXPIRED",CacheValidity.EXPIRED_MESSAGE);
        checkVersion(cache, expectedVersion);
        var change = new CacheChange();
        change.id = UUID.randomUUID().toString(); change.cacheId=cacheId; change.cacheVersion=expectedVersion;
        change.serviceId=cache.getServiceUsage().getExternalService().getId(); change.actor=owner.subject(); change.actorIssuer=owner.issuer(); change.reason=reason;
        change.serviceUsageId=cache.getServiceUsage().getId();
        change.clientCode=cache.getServiceUsage().getClientSystem().getCode();
        change.beforeContent=cache.getResponseContent(); change.afterContent=newResponse;
        change.beforeContentType=cache.getContentType(); change.createdAt=clock.instant();
        change.expiresAt=change.createdAt.plusSeconds(900);
        change.serviceCode=cache.getServiceUsage().getExternalService().getCode();
        String serviceName=cache.getServiceUsage().getExternalService().getName();
        change.serviceName=serviceName==null || serviceName.isBlank() ? null : serviceName;
        change.actorName=authorization.displayName();
        changes.save(change);
        return previewView(change);
    }
    /** The former direct-write path is permanently disabled, including calls inside the application. */
    public Preview confirm(String id, String actor) {
        throw error(HttpStatus.GONE,"DIRECT_CONFIRM_DISABLED","Doğrudan kaydetme kapatıldı. Değişiklik talebini onaya gönderin.");
    }
    private ResponseCache load(long id) { return caches.findById(id).orElseThrow(() -> error(HttpStatus.NOT_FOUND,"CACHE_NOT_FOUND","Cache kaydı bulunamadı veya temizlenmiş.")); }
    private CacheView view(ResponseCache c) { authorization.requireRead(); return new CacheView(c.getId(),c.getVersion(),c.getServiceUsage().getExternalService().getCode(),c.getResponseContent(),c.getContentType(),c.getCreatedAt(),c.getServiceUsage().getRetentionIntervalDuration(),CacheValidity.expired(c,clock.instant()),c.getServiceUsage().getClientSystem().getCode(),c.getServiceUsage().getId()); }
    private Preview previewView(CacheChange c) { return new Preview(c.id,c.cacheId,c.actor,c.reason,c.beforeContent,c.afterContent,c.expiresAt,c.appliedAt); }
    private void checkVersion(ResponseCache c, long version) { if (c.getVersion()!=version) throw error(HttpStatus.CONFLICT,"CACHE_CHANGED","Kayıt değişti; güncel içeriği okuyup yeniden önizleyin."); }
    private ProxyException error(HttpStatus status, String code, String message) { return new ProxyException(status,code,message); }
}
