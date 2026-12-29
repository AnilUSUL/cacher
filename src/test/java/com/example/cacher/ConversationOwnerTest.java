package com.example.cacher;

import com.example.cacher.agent.conversation.ConversationOwner;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import static org.assertj.core.api.Assertions.*;

class ConversationOwnerTest {
    @Test void rejectsLegacyBasicAuthentication() {
        var auth = UsernamePasswordAuthenticationToken.authenticated("editor", "unused", List.of());
        assertThatThrownBy(() -> ConversationOwner.from(auth)).isInstanceOf(AccessDeniedException.class);
    }

    @Test void usesJwtIssuerAndSubjectInsteadOfDisplayName() {
        var jwt = Jwt.withTokenValue("unit-test").header("alg", "RS256")
                .issuer("http://localhost:8180/realms/cacher").subject("user-123")
                .claim("preferred_username", "editor").build();
        var auth = new JwtAuthenticationToken(jwt, List.of(), "editor");
        assertThat(ConversationOwner.from(auth))
                .isEqualTo(new ConversationOwner("http://localhost:8180/realms/cacher", "user-123"));
    }

    @Test void rejectsMissingUnauthenticatedAndAnonymousIdentities() {
        assertThatThrownBy(() -> ConversationOwner.from(null)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> ConversationOwner.from(UsernamePasswordAuthenticationToken.unauthenticated("editor", "unused")))
                .isInstanceOf(AccessDeniedException.class);
        var anonymous = new AnonymousAuthenticationToken("key", "anonymousUser", List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS")));
        assertThatThrownBy(() -> ConversationOwner.from(anonymous)).isInstanceOf(AccessDeniedException.class);
    }
}
