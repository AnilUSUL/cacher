package com.example.cacher.agent;

import com.example.cacher.agent.conversation.ConversationOwner;
import com.example.cacher.agent.security.AgentAuthorization;
import com.example.cacher.entity.ResponseCache;
import com.example.cacher.exception.ProxyException;
import com.example.cacher.repository.*;
import java.time.*;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ChangeRequestService {
    private final CacheChangeRepository changes;
    private final ResponseCacheRepository caches;
    private final ExternalServiceRepository services;
    private final ServiceUsageRepository usages;
    private final AgentAuthorization authorization;
    private final Clock clock;
    private final ChangeRequestProperties properties;
    private final DefinitionChangeService definitions;

    public ChangeRequestService(CacheChangeRepository changes, ResponseCacheRepository caches,
            ExternalServiceRepository services, ServiceUsageRepository usages,
            AgentAuthorization authorization, Clock clock, ChangeRequestProperties properties, DefinitionChangeService definitions) {
        this.changes=changes; this.caches=caches; this.services=services; this.usages=usages;
        this.definitions=definitions; this.authorization=authorization; this.clock=clock; this.properties=properties;
    }
    public enum View { MINE, REVIEW }
    public record Summary(String id, long version, Long cacheId, String serviceCode, ChangeStatus status,
            String actor, String actorIssuer, String reason, Instant createdAt, Instant submittedAt,
            Instant expiresAt, Instant reviewedAt, Instant appliedAt, boolean legacyApplied,
            String actorName, String serviceName, OperationType operationType, String clientCode, Long serviceUsageId) {}
    public record Detail(Summary request, String beforeContent, String afterContent,
            String reviewerSubject, String reviewerIssuer, String reviewerUsername, String reviewComment,
            boolean canSubmit, boolean canApprove, boolean canReject) {}
    public record Results(List<Summary> items, int page, int size, long totalElements, int totalPages) {}

    @Transactional(readOnly=true)
    public Results list(View view, ChangeStatus status, int page, int size) {
        return list(view,status,page,size,null,null,null,CacheChangeSearch.SortField.requestedAt,org.springframework.data.domain.Sort.Direction.DESC);
    }

    @Transactional(readOnly=true)
    public Results list(View view, ChangeStatus status, int page, int size, String requestId,
            String actorName, String serviceName, CacheChangeSearch.SortField sortBy,
            org.springframework.data.domain.Sort.Direction direction) {
        return list(view,status,page,size,requestId,actorName,serviceName,sortBy,direction,null,null);
    }

    @Transactional(readOnly=true)
    public Results list(View view, ChangeStatus status, int page, int size, String requestId,
            String actorName, String serviceName, CacheChangeSearch.SortField sortBy,
            org.springframework.data.domain.Sort.Direction direction, LocalDate requestedFrom, LocalDate requestedTo) {
        return list(view,status,page,size,requestId,actorName,serviceName,sortBy,direction,requestedFrom,requestedTo,null);
    }
    @Transactional(readOnly=true)
    public Results list(View view, ChangeStatus status, int page, int size, String requestId,
            String actorName, String serviceName, CacheChangeSearch.SortField sortBy,
            org.springframework.data.domain.Sort.Direction direction, LocalDate requestedFrom, LocalDate requestedTo, OperationType operationType) {
        authorization.requireUpdate();
        if ((requestedFrom!=null && (requestedFrom.getYear()<1 || requestedFrom.getYear()>9999))
                || (requestedTo!=null && (requestedTo.getYear()<1 || requestedTo.getYear()>9999))
                || (requestedFrom!=null && requestedTo!=null && requestedFrom.isAfter(requestedTo)))
            throw error(HttpStatus.BAD_REQUEST,"INVALID_DATE_RANGE","Başlangıç tarihi bitiş tarihinden sonra olamaz; tarihler 0001–9999 aralığında olmalı.");
        var zone=ZoneId.of("Europe/Istanbul");
        Instant from=requestedFrom==null ? null : requestedFrom.atStartOfDay(zone).toInstant();
        // datetime2 has no values outside years 0001–9999. Avoid sending out-of-range JDBC bounds.
        if (from!=null && from.isBefore(Instant.parse("0001-01-01T00:00:00Z"))) from=Instant.parse("0001-01-01T00:00:00Z");
        Instant to=requestedTo==null || requestedTo.equals(LocalDate.of(9999,12,31))
                ? null : requestedTo.plusDays(1).atStartOfDay(zone).toInstant();
        if (requestId!=null && requestId.length()>36 || actorName!=null && actorName.length()>255
                || serviceName!=null && serviceName.length()>200 || sortBy==null || direction==null)
            throw error(HttpStatus.BAD_REQUEST,"INVALID_FILTER","Filtre veya sıralama değeri geçersiz.");
        if (view==null || page<0 || size<1 || size>100)
            throw error(HttpStatus.BAD_REQUEST,"INVALID_PAGE","Sayfa en az 0, boyut 1–100 olmalı.");
        if (view==View.REVIEW) authorization.requireReview();
        var owner=authorization.owner();
        var rows=changes.findAll(CacheChangeSearch.match(owner,view==View.REVIEW,status,clock.instant(),
                requestId,actorName,serviceName,sortBy,direction,from,to,operationType),PageRequest.of(page,size));
        return new Results(rows.stream().map(this::summary).toList(),page,size,rows.getTotalElements(),rows.getTotalPages());
    }
    @Transactional(readOnly=true)
    public Detail get(String id) {
        authorization.requireUpdate();
        var change=changes.findById(id).orElseThrow(this::notFound);
        if (!change.ownedBy(authorization.owner()) && (!authorization.canReview() || change.submittedAt==null)) throw notFound();
        return detail(change);
    }

    @Transactional(timeout=30, noRollbackFor=TerminalStateException.class)
    public Detail submit(String id) {
        authorization.requireUpdate();
        var change=changes.findLocked(id).filter(c -> c.ownedBy(authorization.owner())).orElseThrow(this::notFound);
        // A retry never extends the submitted request's lifetime or changes its contents.
        if (change.status==ChangeStatus.PENDING_APPROVAL) { requireUnexpired(change); return detail(change); }
        requireStatus(change,ChangeStatus.DRAFT);
        requireUnexpired(change);
        applicableCache(change);
        // Capture the authenticated sender's Keycloak username when the draft is submitted.
        change.actorName=authorization.displayName();
        change.status=ChangeStatus.PENDING_APPROVAL;
        change.submittedAt=clock.instant();
        change.expiresAt=change.submittedAt.plus(properties.approvalTtl());
        changes.flush();
        return detail(change);
    }

    @Transactional(timeout=30, noRollbackFor=TerminalStateException.class)
    public Detail approve(String id, long version, String comment) {
        authorization.requireApprove();
        validateDecision(version,comment,false);
        var change=reviewable(id);
        if (replayed(change,ChangeStatus.APPROVED)) return detail(change);
        requireStatus(change,ChangeStatus.PENDING_APPROVAL);
        requireUnexpired(change);
        requireVersion(change,version);
        if(change.operationType==OperationType.CACHE_CONTENT) {
            var cache=applicableCache(change);
            cache.updateContent(change.afterContent,"application/json;charset=UTF-8");
            caches.saveAndFlush(cache);
        } else definitions.apply(change);
        recordDecision(change,ChangeStatus.APPROVED,comment);
        change.appliedAt=change.reviewedAt;
        changes.flush();
        return detail(change);
    }

    @Transactional(timeout=30, noRollbackFor=TerminalStateException.class)
    public Detail reject(String id, long version, String comment) {
        authorization.requireReject();
        validateDecision(version,comment,true);
        var change=reviewable(id);
        if (replayed(change,ChangeStatus.REJECTED)) return detail(change);
        requireStatus(change,ChangeStatus.PENDING_APPROVAL);
        requireUnexpired(change);
        requireVersion(change,version);
        recordDecision(change,ChangeStatus.REJECTED,comment);
        changes.flush();
        return detail(change);
    }
    private CacheChange reviewable(String id) {
        var change=changes.findLocked(id).orElseThrow(this::notFound);
        if (change.ownedBy(authorization.owner()))
            throw error(HttpStatus.FORBIDDEN,"SELF_REVIEW_FORBIDDEN","Kendi değişiklik talebinize karar veremezsiniz.");
        if (change.submittedAt==null) throw notFound();
        return change;
    }
    private boolean replayed(CacheChange change, ChangeStatus expected) {
        var owner=authorization.owner();
        return change.status==expected && owner.subject().equals(change.reviewerSubject)
                && owner.issuer().equals(change.reviewerIssuer);
    }
    private void validateDecision(long version,String comment,boolean required) {
        if (version<0 || (comment!=null && comment.length()>1000) || (required && (comment==null || comment.isBlank())))
            throw error(HttpStatus.BAD_REQUEST,"INVALID_DECISION","Geçerli sürüm ve en fazla 1000 karakter açıklama gerekli; red gerekçesi boş olamaz.");
    }
    private void recordDecision(CacheChange change,ChangeStatus status,String comment) {
        var owner=authorization.owner();
        change.status=status; change.reviewerSubject=owner.subject(); change.reviewerIssuer=owner.issuer();
        change.reviewerUsername=authorization.displayName();
        change.reviewedAt=clock.instant(); change.reviewComment=comment==null ? null : comment.trim();
    }
    private void requireStatus(CacheChange change,ChangeStatus expected) {
        if (change.status!=expected) throw error(HttpStatus.CONFLICT,"CHANGE_NOT_PENDING","Talep bu işlem için uygun durumda değil: "+change.status);
    }
    private void requireVersion(CacheChange change,long version) {
        if (change.version!=version) throw error(HttpStatus.CONFLICT,"CHANGE_VERSION_CONFLICT","Talep değişti. Güncel talebi yeniden açın.");
    }
    private void requireUnexpired(CacheChange change) {
        if (!change.expiresAt.isAfter(clock.instant())) {
            change.status=ChangeStatus.EXPIRED;
            throw new TerminalStateException("CHANGE_EXPIRED","Talebin süresi doldu. Yeni bir talep hazırlayın.");
        }
    }
    private ResponseCache applicableCache(CacheChange change) {
        // Same service -> usage lock order as proxy calls and cache cleanup. The request lock precedes both.
        if (services.findLockedById(change.serviceId).isEmpty()) throw stale(change,"Cache kaydının servis tanımı artık bulunamıyor.");
        var cache=caches.findById(change.cacheId).orElse(null);
        if (cache==null) throw stale(change,"Cache kaydı silindi. Yeni bir kayıt arayın.");
        if (cache.getVersion()!=change.cacheVersion)
            throw stale(change,"Cache sürümü önizlemeden sonra değişmiş. Güncel kaydı yükleyip yeni bir önizleme hazırlayın.");
        if (!cache.getServiceUsage().getExternalService().getId().equals(change.serviceId))
            throw stale(change,"Cache kaydının servis ilişkisi değişmiş. Güncel kaydı yeniden sorgulayın.");
        if (!java.util.Objects.equals(cache.getServiceUsage().getId(),change.serviceUsageId)
                || !java.util.Objects.equals(cache.getServiceUsage().getClientSystem().getCode(),change.clientCode))
            throw stale(change,"Cache kaydının client veya servis kullanım ilişkisi değişmiş. Güncel kaydı yeniden sorgulayın.");
        var usage=usages.findLockedById(cache.getServiceUsage().getId()).orElse(null);
        if (usage==null || !usage.getExternalService().getId().equals(change.serviceId))
            throw stale(change,"Cache kaydının servis kullanım tanımı değişmiş veya silinmiş.");
        if (CacheValidity.expired(cache,clock.instant())) {
            change.status=ChangeStatus.STALE;
            throw new TerminalStateException("CACHE_EXPIRED",CacheValidity.EXPIRED_MESSAGE);
        }
        return cache;
    }
    private TerminalStateException stale(CacheChange change,String message) {
        change.status=ChangeStatus.STALE;
        return new TerminalStateException("CHANGE_STALE",message);
    }
    private ChangeStatus effectiveStatus(CacheChange change) {
        return (change.status==ChangeStatus.DRAFT || change.status==ChangeStatus.PENDING_APPROVAL)
                && !change.expiresAt.isAfter(clock.instant()) ? ChangeStatus.EXPIRED : change.status;
    }
    private Summary summary(CacheChange change) {
        return new Summary(change.id,change.version,change.cacheId,change.serviceCode,effectiveStatus(change),
                change.actor,change.actorIssuer,change.reason,change.createdAt,change.submittedAt,
                change.expiresAt,change.reviewedAt,change.appliedAt,change.legacyApplied,
                change.actorName==null || change.actorName.isBlank() || change.actorName.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}") ? null : change.actorName,change.serviceName,change.operationType,change.clientCode,change.serviceUsageId);
    }
    private Detail detail(CacheChange change) {
        boolean own=change.ownedBy(authorization.owner());
        boolean pending=effectiveStatus(change)==ChangeStatus.PENDING_APPROVAL;
        return new Detail(summary(change),change.beforeContent,change.afterContent,change.reviewerSubject,
                change.reviewerIssuer,change.reviewerUsername,change.reviewComment,own && effectiveStatus(change)==ChangeStatus.DRAFT && authorization.canUpdate(),
                !own && pending && authorization.canApprove(),!own && pending && authorization.canReject());
    }
    private ProxyException notFound() { return error(HttpStatus.NOT_FOUND,"CHANGE_NOT_FOUND","Değişiklik talebi bulunamadı."); }
    private ProxyException error(HttpStatus status,String code,String message) { return new ProxyException(status,code,message); }
    // Only stale/expired terminal status changes commit with a 409. All write failures still roll back.
    public static final class TerminalStateException extends ProxyException {
        TerminalStateException(String code,String message) { super(HttpStatus.CONFLICT,code,message); }
    }
}
