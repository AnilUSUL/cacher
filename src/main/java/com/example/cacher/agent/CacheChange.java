package com.example.cacher.agent;

import jakarta.persistence.*;
import org.hibernate.annotations.Nationalized;
import java.time.Instant;

/** Pending preview and durable audit; deliberately no FK to evictable cache rows. */
@Entity
@Table(name = "cache_change")
public class CacheChange {
    @Id @Column(length = 36) String id;
    @Column(name = "cache_id") Long cacheId;
    @Column(name = "cache_version", nullable = false) long cacheVersion;
    @Column(name = "service_id") Long serviceId;
    @Column(name = "service_usage_id") Long serviceUsageId;
    @Column(name = "client_code", length = 64) String clientCode;
    @Nationalized @Column(name = "actor", nullable = false, length = 255) String actor;
    @Column(name = "actor_issuer", nullable = false, length = 512) String actorIssuer;
    @Nationalized @Column(name = "reason", nullable = false, length = 1000) String reason;
    @Nationalized @Column(name = "before_content", columnDefinition = "nvarchar(max)") String beforeContent;
    @Nationalized @Column(name = "after_content", columnDefinition = "nvarchar(max)") String afterContent;
    @Column(name = "before_content_type", length = 255) String beforeContentType;
    @Column(name = "created_at", columnDefinition = "datetime2(6)", nullable = false) Instant createdAt;
    @Column(name = "expires_at", columnDefinition = "datetime2(6)", nullable = false) Instant expiresAt;
    @Column(name = "applied_at", columnDefinition = "datetime2(6)") Instant appliedAt;
    @Version @org.hibernate.annotations.ColumnDefault("0")
    @Column(nullable=false) long version;
    @Enumerated(EnumType.STRING) @Column(nullable=false, length=32)
    @org.hibernate.annotations.ColumnDefault("'DRAFT'") ChangeStatus status=ChangeStatus.DRAFT;
    @Column(name="service_code", length=64) String serviceCode;
    @Nationalized @Column(name="actor_name", length=255) String actorName;
    @Nationalized @Column(name="service_name", length=200) String serviceName;
    @Column(name="submitted_at", columnDefinition="datetime2(6)") Instant submittedAt;
    @Column(name="reviewer_subject", length=255) @Nationalized String reviewerSubject;
    @Column(name="reviewer_issuer", length=512) String reviewerIssuer;
    @Column(name="reviewer_username", length=255) @Nationalized String reviewerUsername;
    @Column(name="reviewed_at", columnDefinition="datetime2(6)") Instant reviewedAt;
    @Column(name="review_comment", length=1000) @Nationalized String reviewComment;
    @Column(name="legacy_applied", nullable=false) @org.hibernate.annotations.ColumnDefault("0") boolean legacyApplied;
    @Enumerated(EnumType.STRING) @Column(name="operation_type", nullable=false, length=40)
    @org.hibernate.annotations.ColumnDefault("'CACHE_CONTENT'") OperationType operationType=OperationType.CACHE_CONTENT;
    @Nationalized @Column(name="definition_payload", columnDefinition="nvarchar(max)") String definitionPayload;
    boolean ownedBy(com.example.cacher.agent.conversation.ConversationOwner owner) {
        return actor.equals(owner.subject()) && actorIssuer.equals(owner.issuer());
    }
    protected CacheChange() {}
}
