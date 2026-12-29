package com.example.cacher;

import com.example.cacher.agent.security.AgentPermission;
import java.util.Arrays;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

final class TestAgentAuthentication {
    static void all(String username) {
        permissions(username, AgentPermission.values());
    }

    static void permissions(String username, AgentPermission... permissions) {
        authorities(username, Arrays.stream(permissions).map(AgentPermission::authority).toArray(String[]::new));
    }

    static final String ISSUER = "http://localhost:8180/realms/cacher";

    static void authorities(String username, String... authorities) {
        issuerAuthorities(ISSUER, username, authorities);
    }

    static void issuerAuthorities(String issuer, String subject, String... authorities) {
        var context = SecurityContextHolder.createEmptyContext();
        var jwt = Jwt.withTokenValue("unit-test").header("alg","RS256")
                .issuer(issuer).subject(subject).claim("preferred_username","Shared Display Name")
                .issuedAt(java.time.Instant.now()).expiresAt(java.time.Instant.now().plusSeconds(180)).build();
        context.setAuthentication(new JwtAuthenticationToken(jwt,
                Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList()));
        SecurityContextHolder.setContext(context);
    }

    static void clear() {
        SecurityContextHolder.clearContext();
    }

    static void withUsername(String subject, String username) {
        all(subject);
        var context=SecurityContextHolder.getContext();
        var original=(JwtAuthenticationToken)context.getAuthentication();
        var jwt=Jwt.withTokenValue("unit-test")
                .headers(values->values.putAll(original.getToken().getHeaders()))
                .claims(values->{
                    values.putAll(original.getToken().getClaims());
                    if(username==null) values.remove("preferred_username"); else values.put("preferred_username",username);
                    values.put("name","Full Display Name");
                }).build();
        context.setAuthentication(new JwtAuthenticationToken(jwt,original.getAuthorities()));
    }
}
