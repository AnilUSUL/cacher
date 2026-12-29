package com.example.cacher.agent.conversation;

import com.example.cacher.exception.ProxyException;
import com.example.cacher.agent.security.AgentAuthorization;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Short transactions reserve/commit a turn; no database lock is held during the model call. */
@Service
public class AgentConversationStore {
    private final AgentConversationRepository conversations;
    private final ConversationProperties properties;
    private final Clock clock;
    private final AgentAuthorization authorization;

    public AgentConversationStore(AgentConversationRepository conversations, ConversationProperties properties, Clock clock, AgentAuthorization authorization) {
        this.conversations = conversations;
        this.properties = properties;
        this.clock = clock;
        this.authorization = authorization;
    }

    public record ConversationView(UUID id, ConversationDomain domain, Instant createdAt, Instant expiresAt) {}
    public record Turn(UUID conversationId, String processingToken, ConversationDomain domain, String history) {}

    @Transactional
    public ConversationView create(ConversationOwner owner, ConversationDomain domain) {
        if (domain == null) throw new IllegalArgumentException("Sohbet alanı gerekli.");
        authorization.requireRead();
        var conversation = new AgentConversation();
        conversation.id = UUID.randomUUID().toString();
        conversation.ownerIssuer = owner.issuer();
        conversation.ownerSubject = owner.subject();
        conversation.domain = domain;
        conversation.accessScope = authorization.operationsScope();
        conversation.history = "[]";
        conversation.createdAt = clock.instant();
        conversation.updatedAt = conversation.createdAt;
        conversation.expiresAt = conversation.createdAt.plus(properties.ttl());
        conversations.save(conversation);
        return new ConversationView(UUID.fromString(conversation.id), domain, conversation.createdAt, conversation.expiresAt);
    }

    @Transactional
    public Turn begin(UUID id, ConversationOwner owner) {
        var conversation = owned(id, owner);
        authorization.requireRead();
        requireSameScope(conversation);
        var now = clock.instant();
        requireNotExpired(conversation, now);
        if (conversation.processingToken != null && conversation.processingUntil.isAfter(now)) {
            throw error(HttpStatus.CONFLICT, "CONVERSATION_BUSY", "Bu sohbet için yanıt hazırlanıyor. Tamamlanmasını bekleyin.");
        }
        conversation.processingToken = UUID.randomUUID().toString();
        conversation.processingUntil = now.plus(properties.processingTimeout());
        return new Turn(id, conversation.processingToken, conversation.domain, conversation.history);
    }

    @Transactional
    public void complete(Turn turn, ConversationOwner owner, String history) {
        var conversation = conversations.findLocked(turn.conversationId().toString())
                .filter(c -> c.ownedBy(owner)).orElseThrow(this::changed);
        authorization.requireRead();
        requireSameScope(conversation);
        var now = clock.instant();
        requireNotExpired(conversation, now);
        if (!turn.processingToken().equals(conversation.processingToken)
                || conversation.processingUntil == null || !conversation.processingUntil.isAfter(now)) {
            throw changed();
        }
        conversation.history = history;
        conversation.updatedAt = now;
        clearProcessing(conversation);
    }

    @Transactional
    public void release(Turn turn, ConversationOwner owner) {
        conversations.findLocked(turn.conversationId().toString())
                .filter(c -> c.ownedBy(owner) && turn.processingToken().equals(c.processingToken))
                .ifPresent(this::clearProcessing);
    }

    @Transactional
    public void delete(UUID id, ConversationOwner owner) {
        // Deleting an active conversation invalidates any in-flight result instead of recreating the history.
        conversations.delete(owned(id, owner));
    }

    private AgentConversation owned(UUID id, ConversationOwner owner) {
        return conversations.findLocked(id.toString()).filter(c -> c.ownedBy(owner))
                .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "CONVERSATION_NOT_FOUND", "Sohbet bulunamadı."));
    }

    private void requireNotExpired(AgentConversation conversation, Instant now) {
        if (!conversation.expiresAt.isAfter(now)) {
            throw error(HttpStatus.GONE, "CONVERSATION_EXPIRED", "Sohbet süresi doldu. Yeni bir sohbet başlatın.");
        }
    }

    private void requireSameScope(AgentConversation conversation) {
        // Mixed-domain history must not reach the model after access to one domain changes.
        if (!authorization.operationsScope().equals(conversation.accessScope)) {
            throw error(HttpStatus.CONFLICT, "CONVERSATION_CHANGED", "İşlem yetkileriniz değişti. Yeni bir sohbet başlatın.");
        }
    }

    private void clearProcessing(AgentConversation conversation) {
        conversation.processingToken = null;
        conversation.processingUntil = null;
    }

    private ProxyException changed() {
        return error(HttpStatus.CONFLICT, "CONVERSATION_CHANGED", "Sohbet silindi veya işlem süresi doldu. Yanıt geçmişe kaydedilmedi.");
    }

    private ProxyException error(HttpStatus status, String code, String message) {
        return new ProxyException(status, code, message);
    }
}
