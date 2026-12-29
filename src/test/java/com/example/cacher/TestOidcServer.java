package com.example.cacher;

import com.example.cacher.agent.security.AgentPermission;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.function.Consumer;

/** Local discovery/JWKS server; HTTP tests use the real production JWT decoder. */
final class TestOidcServer implements AutoCloseable {
    final RSAKey key;
    final HttpServer server;
    final String issuer;

    TestOidcServer() {
        try {
            key = new RSAKeyGenerator(2048).keyID("test-signing-key").generate();
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            issuer = "http://127.0.0.1:" + server.getAddress().getPort() + "/realms/cacher";
            server.createContext("/realms/cacher/.well-known/openid-configuration", exchange -> {
                byte[] body = ("{\"issuer\":\"" + issuer + "\",\"jwks_uri\":\"" + issuer + "/certs\"}")
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.createContext("/realms/cacher/certs", exchange -> {
                byte[] body = new JWKSet(key.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    String token(String subject, AgentPermission... permissions) {
        return token(builder -> builder.subject(subject).claim("authorization", Map.of("permissions",
                Arrays.stream(permissions).map(p -> Map.of("rsname", p.resourceName(), "scopes", List.of(p.scope()))).toList())));
    }

    String token(Consumer<JWTClaimsSet.Builder> customization) {
        return token(key, customization);
    }

    String token(RSAKey signingKey, Consumer<JWTClaimsSet.Builder> customization) {
        try {
            var builder = new JWTClaimsSet.Builder().issuer(issuer).subject("user-123").audience("cacher-api")
                    .issueTime(Date.from(Instant.now())).expirationTime(Date.from(Instant.now().plusSeconds(180)))
                    .claim("preferred_username", "Same Display Name").claim("typ", "Bearer");
            customization.accept(builder);
            var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).type(JOSEObjectType.JWT).build(),
                    builder.build());
            jwt.sign(new RSASSASigner(signingKey));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Override public void close() { server.stop(0); }
}
