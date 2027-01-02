package com.example.cacher.agent;

import com.example.cacher.agent.conversation.*;
import com.example.cacher.agent.security.AgentAuthorization;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/agent")
@ConditionalOnProperty(name="cacher.agent.enabled", havingValue="true")
public class CacheAgentController {
    private final AgentConversationService conversations;
    private final AgentConversationStore conversationStore;
    private final CacheEditorService editor;
    private final AgentAuthorization authorization;
    public CacheAgentController(AgentConversationService conversations, AgentConversationStore conversationStore,
            CacheEditorService editor, AgentAuthorization authorization) {
        this.conversations=conversations; this.conversationStore=conversationStore; this.editor=editor;
        this.authorization=authorization;
    }
    public record CreateConversationRequest(@NotNull ConversationDomain domain) {}
    public record ChatRequest(@NotNull UUID conversationId, @NotBlank @Size(max=4000) String message) {}
    public record CacheSearchRequest(@NotBlank @Size(max=64) String clientCode, @NotBlank @Size(max=100) String serviceCode,
            @NotBlank @Size(max=100000) String requestContent) {}
    public record PreviewRequest(@Positive long cacheId, @PositiveOrZero long version,
            @NotBlank @Size(max=100000) String response, @NotBlank @Size(max=1000) String reason) {}
    public record AgentSession(String subject, String issuer, String username, Instant expiresAt) {}
    @GetMapping("/session")
    public AgentSession session(@AuthenticationPrincipal Jwt jwt) {
        String username=jwt.getClaimAsString("preferred_username");
        return new AgentSession(jwt.getSubject(),jwt.getIssuer().toString(),
                username == null || username.isBlank() ? jwt.getSubject() : username,jwt.getExpiresAt());
    }
    @GetMapping("/permissions")
    public AgentAuthorization.Permissions permissions() {
        return authorization.permissions();
    }
    @PostMapping("/conversations")
    @ResponseStatus(HttpStatus.CREATED)
    public AgentConversationStore.ConversationView createConversation(
            @Valid @RequestBody CreateConversationRequest request, Authentication authentication) {
        return conversationStore.create(ConversationOwner.from(authentication), request.domain());
    }
    @PostMapping("/chat")
    public CacheAgentService.Reply chat(@Valid @RequestBody ChatRequest request, Authentication authentication) {
        return conversations.chat(request.conversationId(), ConversationOwner.from(authentication), request.message());
    }
    @DeleteMapping("/conversations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset(@PathVariable UUID id, Authentication authentication) {
        conversationStore.delete(id, ConversationOwner.from(authentication));
    }
    @GetMapping("/cache/{id}")
    public CacheEditorService.CacheView get(@PathVariable long id) { return editor.get(id); }
    @GetMapping("/services")
    public java.util.List<String> services() { return editor.serviceCodes(); }
    @GetMapping("/client-codes")
    public java.util.List<String> clients() { return editor.clientCodes(); }
    @PostMapping("/cache/search")
    public CacheEditorService.CacheView search(@Valid @RequestBody CacheSearchRequest request) {
        return editor.find(request.clientCode(), request.serviceCode(), request.requestContent());
    }
    @PostMapping("/previews")
    public CacheEditorService.Preview preview(@Valid @RequestBody PreviewRequest request, Principal principal) {
        return editor.preview(request.cacheId(),request.version(),request.response(),request.reason(),principal.getName());
    }
    @PostMapping("/previews/{id}/confirm")
    public CacheEditorService.Preview confirm(@PathVariable String id, Principal principal) { return editor.confirm(id,principal.getName()); }
}
