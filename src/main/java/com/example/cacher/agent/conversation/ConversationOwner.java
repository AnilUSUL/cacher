package com.example.cacher.agent.conversation;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** Identity comes from Spring Security, never from request JSON. */
public record ConversationOwner(String issuer, String subject) {
    public ConversationOwner {
        if (issuer == null || issuer.isBlank() || issuer.length() > 512
                || subject == null || subject.isBlank() || subject.length() > 255) {
            throw new IllegalArgumentException("Geçerli sohbet sahibi gerekli.");
        }
    }

    public static ConversationOwner from(Authentication authentication) {
        if (authentication != null && authentication.isAuthenticated()) {
            if (authentication instanceof JwtAuthenticationToken jwt && jwt.getToken().getClaimAsString("iss") != null) {
                try {
                    return new ConversationOwner(jwt.getToken().getClaimAsString("iss"), jwt.getToken().getSubject());
                } catch (IllegalArgumentException invalidIdentity) {
                    throw new AccessDeniedException("Token kullanıcısı doğrulanamadı.");
                }
            }

        }
        throw new AccessDeniedException("Sohbet kullanıcısı doğrulanamadı.");
    }
}
