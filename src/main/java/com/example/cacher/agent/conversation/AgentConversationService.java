package com.example.cacher.agent.conversation;

import com.example.cacher.agent.CacheAgentService;
import com.example.cacher.exception.ProxyException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;

@Service
public class AgentConversationService {
    private final AgentConversationStore store;
    private final CacheAgentService agent;
    private final ObjectMapper mapper;

    public AgentConversationService(AgentConversationStore store, CacheAgentService agent, ObjectMapper mapper) {
        this.store = store;
        this.agent = agent;
        this.mapper = mapper;
    }

    // Deliberately no transaction around the external model call.
    public CacheAgentService.Reply chat(UUID conversationId, ConversationOwner owner, String message) {
        var turn = store.begin(conversationId, owner);
        try {
            if (!(mapper.readTree(turn.history()) instanceof ArrayNode history)) {
                throw new ProxyException(HttpStatus.CONFLICT, "CONVERSATION_INVALID", "Sohbet geçmişi geçersiz. Yeni bir sohbet başlatın.");
            }
            var reply = agent.chat(history, message, turn.domain());
            store.complete(turn, owner, mapper.writeValueAsString(history));
            return reply;
        } catch (RuntimeException failure) {
            try {
                store.release(turn, owner);
            } catch (RuntimeException releaseFailure) {
                // A failed cleanup must not hide the original failure; the processing lease can expire.
                failure.addSuppressed(releaseFailure);
            }
            throw failure;
        }
    }
}
