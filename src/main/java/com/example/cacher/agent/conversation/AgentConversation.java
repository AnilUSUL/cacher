package com.example.cacher.agent.conversation;

import jakarta.persistence.*;
import java.time.Instant;
import org.hibernate.annotations.Nationalized;

@Entity
@Table(name = "agent_conversation")
public class AgentConversation {
    @Id @Column(length = 36) String id;
    @Version @Column(nullable = false) long version;
    @Column(name = "owner_issuer", nullable = false, length = 512) String ownerIssuer;
    @Nationalized @Column(name = "owner_subject", nullable = false, length = 255) String ownerSubject;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 16) ConversationDomain domain;
    @Column(name = "access_scope", length = 128) String accessScope;
    @Nationalized @Column(name = "history_content", nullable = false, columnDefinition = "nvarchar(max)") String history;
    @Column(name = "created_at", nullable = false, columnDefinition = "datetime2(6)") Instant createdAt;
    @Column(name = "updated_at", nullable = false, columnDefinition = "datetime2(6)") Instant updatedAt;
    @Column(name = "expires_at", nullable = false, columnDefinition = "datetime2(6)") Instant expiresAt;
    @Column(name = "processing_token", length = 36) String processingToken;
    @Column(name = "processing_until", columnDefinition = "datetime2(6)") Instant processingUntil;

    protected AgentConversation() {}

    boolean ownedBy(ConversationOwner owner) {
        // Exact identity comparison also protects databases with case-insensitive collations.
        return ownerIssuer.equals(owner.issuer()) && ownerSubject.equals(owner.subject());
    }
}
