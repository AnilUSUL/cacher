package com.example.cacher.agent;

import com.example.cacher.agent.security.RptAuthoritiesConverter;
import org.springframework.context.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;

@Configuration
@EnableConfigurationProperties({ChangeRequestProperties.class, AgentProperties.class, com.example.cacher.agent.conversation.ConversationProperties.class})
public class AgentSecurityConfig {
    @Bean
    org.springframework.web.cors.CorsConfigurationSource agentCors(
            @org.springframework.beans.factory.annotation.Value("${cacher.agent.allowed-origins:http://localhost:5173,http://127.0.0.1:5173,http://localhost:4173,http://127.0.0.1:4173}") String origins) {
        var cors = new org.springframework.web.cors.CorsConfiguration();
        cors.setAllowedOrigins(java.util.Arrays.stream(origins.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList());
        cors.setAllowedMethods(java.util.List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(java.util.List.of("Authorization", "Content-Type", "X-Operation-Id"));
        cors.setExposedHeaders(java.util.List.of("WWW-Authenticate"));
        cors.setAllowCredentials(false);
        cors.setMaxAge(3600L);
        var source = new org.springframework.web.cors.UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/v1/agent/**", cors);
        return source;
    }

    // Boot adds this validator to its signature/issuer/audience/time validators.
    @Bean
    OAuth2TokenValidator<Jwt> agentRequiredClaims() {
        return jwt -> {
            String subject = jwt.getSubject();
            String issuer = jwt.getClaimAsString("iss");
            if (subject == null || subject.isBlank() || subject.length() > 255
                    || issuer == null || issuer.isBlank() || issuer.length() > 512 || jwt.getExpiresAt() == null) {
                return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Required token claims are invalid.", null));
            }
            return OAuth2TokenValidatorResult.success();
        };
    }

    private final AuthenticationEntryPoint unauthorized = (request, response, exception) -> {
        response.setStatus(401);
        response.setHeader("WWW-Authenticate", "Bearer");
        response.setContentType("application/problem+json;charset=UTF-8");
        response.getWriter().write("""
            {"status":401,"code":"UNAUTHORIZED","detail":"Geçerli bir Keycloak Bearer token gerekli."}
            """);
    };
    private final AccessDeniedHandler forbidden = (request, response, exception) -> {
        response.setStatus(403);
        response.setContentType("application/problem+json;charset=UTF-8");
        response.getWriter().write("""
            {"status":403,"code":"ACCESS_DENIED","detail":"Bu işlem için yetkiniz yok."}
            """);
    };

    @Bean @Order(1)
    SecurityFilterChain agentSecurity(HttpSecurity http, AgentProperties properties,
            org.springframework.web.cors.CorsConfigurationSource agentCors) throws Exception {
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(new RptAuthoritiesConverter());
        // Principal name remains the stable sub claim, never preferred_username.
        http.securityMatcher("/api/v1/agent/**")
            .cors(cors -> cors.configurationSource(agentCors))
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .requestCache(cache -> cache.disable())
            .csrf(csrf -> csrf.disable()) // Only Authorization headers authenticate; no cookie or Basic login.
            .httpBasic(basic -> basic.disable())
            .formLogin(form -> form.disable())
            .logout(logout -> logout.disable())
            .authorizeHttpRequests(auth -> {
                if (properties.enabled()) auth.anyRequest().authenticated();
                else auth.anyRequest().denyAll();
            })
            .oauth2ResourceServer(resource -> resource
                .jwt(jwt -> jwt.jwtAuthenticationConverter(converter))
                .authenticationEntryPoint(unauthorized)
                .accessDeniedHandler(forbidden))
            .exceptionHandling(errors -> errors.authenticationEntryPoint(unauthorized).accessDeniedHandler(forbidden));
        return http.build();
    }

    @Bean @Order(2)
    SecurityFilterChain proxySecurity(HttpSecurity http) throws Exception {
        // Preserve the existing machine-to-machine proxy contract.
        return http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
            .csrf(csrf -> csrf.disable()).build();
    }
}
