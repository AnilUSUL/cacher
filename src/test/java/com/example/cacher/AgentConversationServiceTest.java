package com.example.cacher;

import com.example.cacher.agent.AgentModel;
import com.example.cacher.agent.CacheAgentService;
import com.example.cacher.agent.conversation.*;
import com.example.cacher.exception.ProxyException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {
    "cacher.agent.enabled=false", "cacher.cleanup.enabled=false",
    "spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.datasource.url=jdbc:h2:mem:conversations;MODE=MSSQLServer;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=",
    "cacher.agent.conversation.ttl=8h", "cacher.agent.conversation.processing-timeout=15m"
})
class AgentConversationServiceTest {
    private static final Instant NOW = Instant.parse("2026-10-25T12:00:00Z");
    private static final ConversationOwner OWNER = new ConversationOwner(TestAgentAuthentication.ISSUER, "editor");
    @Autowired AgentConversationStore store;
    @Autowired AgentConversationService conversations;
    @Autowired CacheAgentService agent;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean AgentModel model;
    @MockitoBean Clock clock;

    @BeforeEach void setup() {
        TestAgentAuthentication.all("editor");
        jdbc.update("DELETE FROM agent_conversation");
        when(clock.instant()).thenReturn(NOW);
        when(model.respond(any(), any())).thenReturn(answer());
    }

    @Test void storesHistoryAndResumesWithAnotherServiceInstanceWithoutAnHttpSession() {
        var conversation = store.create(OWNER, ConversationDomain.CACHE);
        assertThat(conversation.domain()).isEqualTo(ConversationDomain.CACHE);
        assertThat(conversation.expiresAt()).isEqualTo(NOW.plus(Duration.ofHours(8)));
        assertThat(history(conversation.id())).isEqualTo("[]");

        when(model.respond(any(), any())).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return answer();
        });
        conversations.chat(conversation.id(), OWNER, "İlk mesaj");
        var resumed = new AgentConversationService(store, agent, mapper);
        resumed.chat(conversation.id(), OWNER, "İkinci mesaj");

        var stored = (ArrayNode) mapper.readTree(history(conversation.id()));
        assertThat(stored).hasSize(4);
        assertThat(stored.get(0).path("content").asText()).isEqualTo("İlk mesaj");
        assertThat(stored.get(2).path("content").asText()).isEqualTo("İkinci mesaj");
        assertThat(jdbc.queryForObject("SELECT owner_subject FROM agent_conversation", String.class)).isEqualTo("editor");
        assertIdle(conversation.id());
    }

    @Test void hidesExistenceAndRejectsOtherUsersIssuersAndDifferentCase() {
        var id = store.create(OWNER, ConversationDomain.CACHE).id();
        for (var other : java.util.List.of(
                new ConversationOwner("local-basic", "other"),
                new ConversationOwner("local-basic", "EDITOR"),
                new ConversationOwner("http://other.example/realms/cacher", "editor"))) {
            assertThatThrownBy(() -> conversations.chat(id, other, "Oku"))
                    .satisfies(failure -> assertError(failure, HttpStatus.NOT_FOUND, "CONVERSATION_NOT_FOUND"));
            assertThatThrownBy(() -> store.delete(id, other))
                    .satisfies(failure -> assertError(failure, HttpStatus.NOT_FOUND, "CONVERSATION_NOT_FOUND"));
        }
        assertThatThrownBy(() -> conversations.chat(UUID.randomUUID(), OWNER, "Oku"))
                .satisfies(failure -> assertError(failure, HttpStatus.NOT_FOUND, "CONVERSATION_NOT_FOUND"));
        assertThat(history(id)).isEqualTo("[]");
        verifyNoInteractions(model);
    }

    @Test void failedModelCallPreservesPreviousHistoryAndReleasesReservation() {
        var id = store.create(OWNER, ConversationDomain.CACHE).id();
        conversations.chat(id, OWNER, "Başarılı mesaj");
        String before = history(id);
        when(model.respond(any(), any())).thenThrow(new ProxyException(HttpStatus.BAD_GATEWAY, "MODEL_FAILED", "Test failure"));
        assertThatThrownBy(() -> conversations.chat(id, OWNER, "Başarısız mesaj"))
                .satisfies(failure -> assertError(failure, HttpStatus.BAD_GATEWAY, "MODEL_FAILED"));
        assertThat(history(id)).isEqualTo(before);
        assertIdle(id);
        doReturn(answer()).when(model).respond(any(), any());
        conversations.chat(id, OWNER, "Tekrar dene");
        assertThat(history(id)).contains("Tekrar dene").doesNotContain("Başarısız mesaj");
    }

    @Test void rejectsConcurrentTurnsBeforeCallingTheModelTwice() throws Exception {
        var id = store.create(OWNER, ConversationDomain.CACHE).id();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        blockModel(entered, release);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(() -> {
                TestAgentAuthentication.all("editor");
                try { return conversations.chat(id, OWNER, "Birinci"); } finally { TestAgentAuthentication.clear(); }
            });
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> conversations.chat(id, OWNER, "İkinci"))
                        .satisfies(failure -> assertError(failure, HttpStatus.CONFLICT, "CONVERSATION_BUSY"));
            } finally {
                release.countDown();
            }
            assertThat(first.get(5, TimeUnit.SECONDS).message()).isEqualTo("Yanıt");
        }
        verify(model, times(1)).respond(any(), any());
        assertThat(history(id)).contains("Birinci").doesNotContain("İkinci");
        assertIdle(id);
    }

    @Test void deletingDuringModelCallCannotResurrectHistoryOrReturnItsReply() throws Exception {
        var id = store.create(OWNER, ConversationDomain.CACHE).id();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        blockModel(entered, release);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var pending = executor.submit(() -> {
                TestAgentAuthentication.all("editor");
                try { return conversations.chat(id, OWNER, "Silinecek mesaj"); } finally { TestAgentAuthentication.clear(); }
            });
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                store.delete(id, OWNER);
            } finally {
                release.countDown();
            }
            assertThatThrownBy(() -> pending.get(5, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(ProxyException.class)
                    .satisfies(failure -> assertError(failure.getCause(), HttpStatus.CONFLICT, "CONVERSATION_CHANGED"));
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM agent_conversation", Integer.class)).isZero();
    }

    @Test void expiredConversationCannotCallModelButOwnerCanDeleteIt() {
        var id = store.create(OWNER, ConversationDomain.CACHE).id();
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofHours(8)));
        assertThatThrownBy(() -> conversations.chat(id, OWNER, "Geç mesaj"))
                .satisfies(failure -> assertError(failure, HttpStatus.GONE, "CONVERSATION_EXPIRED"));
        verifyNoInteractions(model);
        store.delete(id, OWNER);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM agent_conversation", Integer.class)).isZero();
    }

    @Test void expiryDuringModelCallDoesNotCommitHistory() {
        var id = store.create(OWNER, ConversationDomain.CACHE).id();
        when(model.respond(any(), any())).thenAnswer(invocation -> {
            when(clock.instant()).thenReturn(NOW.plus(Duration.ofHours(8)));
            return answer();
        });
        assertThatThrownBy(() -> conversations.chat(id, OWNER, "Mesaj"))
                .satisfies(failure -> assertError(failure, HttpStatus.GONE, "CONVERSATION_EXPIRED"));
        assertThat(history(id)).isEqualTo("[]");
        assertIdle(id);
    }

    @Test void abandonedLeaseCanBeReplacedAndOldTurnCannotCommitOrReleaseTheNewOne() {
        var id = store.create(OWNER, ConversationDomain.CACHE).id();
        var first = store.begin(id, OWNER);
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofMinutes(16)));
        var second = store.begin(id, OWNER);
        assertThat(second.processingToken()).isNotEqualTo(first.processingToken());
        assertThatThrownBy(() -> store.complete(first, OWNER, "[]"))
                .satisfies(failure -> assertError(failure, HttpStatus.CONFLICT, "CONVERSATION_CHANGED"));
        store.release(first, OWNER);
        assertThatThrownBy(() -> store.begin(id, OWNER))
                .satisfies(failure -> assertError(failure, HttpStatus.CONFLICT, "CONVERSATION_BUSY"));
        store.complete(second, OWNER, "[]");
        assertIdle(id);
    }

    @Test void elapsedProcessingLeaseCannotCommitEvenWhenNobodyReplacedIt() {
        var id = store.create(OWNER, ConversationDomain.CACHE).id();
        var turn = store.begin(id, OWNER);
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofMinutes(15)));
        assertThatThrownBy(() -> store.complete(turn, OWNER, "[]"))
                .satisfies(failure -> assertError(failure, HttpStatus.CONFLICT, "CONVERSATION_CHANGED"));
        store.release(turn, OWNER);
        assertIdle(id);
    }

    @Test void oversizeModelOutputDoesNotPersistAnUnusableHistory() {
        var id = store.create(OWNER, ConversationDomain.CACHE).id();
        var response = mapper.createObjectNode();
        response.putArray("output").addObject().put("type", "message")
                .putArray("content").addObject().put("type", "output_text").put("text", "x".repeat(60_001));
        when(model.respond(any(), any())).thenReturn(response);
        assertThatThrownBy(() -> conversations.chat(id, OWNER, "Mesaj"))
                .satisfies(failure -> assertError(failure, HttpStatus.BAD_REQUEST, "CONVERSATION_LIMIT"));
        assertThat(history(id)).isEqualTo("[]");
        assertIdle(id);
    }

    @Test void existingItemLimitIsPreservedWithoutCallingTheModel() {
        var id = store.create(OWNER, ConversationDomain.CACHE).id();
        var history = mapper.createArrayNode();
        for (int i = 0; i < 100; i++) history.addObject().put("role", "user").put("content", "x");
        jdbc.update("UPDATE agent_conversation SET history_content=? WHERE id=?", history.toString(), id.toString());
        assertThatThrownBy(() -> conversations.chat(id, OWNER, "Yeni mesaj"))
                .satisfies(failure -> assertError(failure, HttpStatus.BAD_REQUEST, "CONVERSATION_LIMIT"));
        assertThat(history(id)).isEqualTo(history.toString());
        assertIdle(id);
        verifyNoInteractions(model);
    }

    @org.junit.jupiter.api.AfterEach void clearAuthentication() { TestAgentAuthentication.clear(); }

    @Test void revokedReadPermissionCannotSendStoredHistoryToModel() {
        var id=store.create(OWNER,ConversationDomain.CACHE).id();
        conversations.chat(id,OWNER,"Özel mesaj"); clearInvocations(model);
        TestAgentAuthentication.permissions("editor");
        assertThatThrownBy(() -> conversations.chat(id,OWNER,"Devam")).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        verifyNoInteractions(model); store.delete(id,OWNER);
    }

    @Test void unifiedHistorySurvivesUnchangedPermissionsButCannotLeakAfterPartialRevocation() {
        var id=store.create(OWNER,ConversationDomain.OPERATIONS).id();
        conversations.chat(id,OWNER,"GIB ve MERSIS özel mesaj");
        TestAgentAuthentication.all("editor");
        conversations.chat(id,OWNER,"Devam");
        var before=history(id);
        clearInvocations(model);
        TestAgentAuthentication.permissions("editor",
            com.example.cacher.agent.security.AgentPermission.CACHE_READ);
        assertThatThrownBy(() -> conversations.chat(id,OWNER,"Eski cache mesajını getir"))
            .satisfies(failure -> assertError(failure,HttpStatus.CONFLICT,"CONVERSATION_CHANGED"));
        verifyNoInteractions(model);
        assertThat(history(id)).isEqualTo(before);
        store.delete(id,OWNER);
        var fresh=store.create(OWNER,ConversationDomain.OPERATIONS);
        conversations.chat(fresh.id(),OWNER,"MERSIS görüntüle");
        assertThat(history(fresh.id())).doesNotContain("GIB ve MERSIS özel mesaj");
    }

    @Test void unifiedTurnCannotCommitWithChangedPermissionScope() {
        var id=store.create(OWNER,ConversationDomain.OPERATIONS).id();
        var turn=store.begin(id,OWNER);
        TestAgentAuthentication.permissions("editor",
            com.example.cacher.agent.security.AgentPermission.CACHE_READ);
        assertThatThrownBy(() -> store.complete(turn,OWNER,"[]"))
            .satisfies(failure -> assertError(failure,HttpStatus.CONFLICT,"CONVERSATION_CHANGED"));
        assertThat(history(id)).isEqualTo("[]");
        store.release(turn,OWNER);
        assertIdle(id);
    }

    private void blockModel(CountDownLatch entered, CountDownLatch release) {
        when(model.respond(any(), any())).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            entered.countDown();
            if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Test latch timed out");
            return answer();
        });
    }

    private tools.jackson.databind.JsonNode answer() {
        return mapper.readTree("{\"output\":[{\"type\":\"message\",\"content\":[{\"type\":\"output_text\",\"text\":\"Yanıt\"}]}]}");
    }

    private String history(UUID id) {
        return jdbc.queryForObject("SELECT history_content FROM agent_conversation WHERE id=?", String.class, id.toString());
    }

    private void assertIdle(UUID id) {
        assertThat(jdbc.queryForObject("SELECT processing_token FROM agent_conversation WHERE id=?", String.class, id.toString())).isNull();
        assertThat(jdbc.queryForObject("SELECT processing_until FROM agent_conversation WHERE id=?", java.sql.Timestamp.class, id.toString())).isNull();
    }

    private static void assertError(Throwable failure, HttpStatus status, String code) {
        assertThat(failure).isInstanceOf(ProxyException.class);
        var error = (ProxyException) failure;
        assertThat(error.getStatus()).isEqualTo(status);
        assertThat(error.getCode()).isEqualTo(code);
    }
}
