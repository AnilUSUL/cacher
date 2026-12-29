package com.example.cacher;

import com.example.cacher.agent.security.RptAuthoritiesConverter;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import static org.assertj.core.api.Assertions.assertThat;

class RptAuthoritiesConverterTest {
    private final RptAuthoritiesConverter converter = new RptAuthoritiesConverter();

    @ParameterizedTest
    @MethodSource("knownPermissions")
    void mapsOnlyTheMatchingResourceAndScope(String resource, String scope, String authority) {
        assertThat(convert(Map.of("permissions", List.of(permission(resource, scope)))))
                .containsExactly(authority);
    }

    static Stream<Arguments> knownPermissions() {
        return Stream.of(
                Arguments.of("cache-records", "read", "PERM_CACHE_READ"),
                Arguments.of("cache-records", "update", "PERM_CACHE_UPDATE"),
                Arguments.of("cache-records", "approve", "PERM_CACHE_APPROVE"),
                Arguments.of("cache-records", "reject", "PERM_CACHE_REJECT"));
    }

    @Test
    void doesNotInferReadOrPageAccessFromUpdate() {
        assertThat(convert(Map.of("permissions", List.of(permission("cache-records", "update")))))
                .containsExactly("PERM_CACHE_UPDATE");
    }

    @Test
    void doesNotMergeResourcesAndScopesAcrossEntries() {
        assertThat(convert(Map.of("permissions", List.of(
                permission("cache-records", "view"),
                permission("unknown-page", "update")))))
                .isEmpty();
    }

    @Test
    void ignoresUnknownAndNonExactNamesAndScopes() {
        assertThat(convert(Map.of("permissions", List.of(
                permission("other-records", "update"),
                permission("CACHE-RECORDS", "update"),
                permission("cache-records ", "update"),
                permission("cache-records", "UPDATE"),
                permission("cache-records", "update "),
                permission("unknown-records", "approve"),
                permission("*", "update"),
                permission("cache-records", "*")))))
                .isEmpty();
    }

    @Test
    void ignoresResourceIdsAndDeduplicatesGrantedPermissions() {
        var first = Map.of("rsid", "first-id", "rsname", "cache-records",
                "scopes", List.of("read", "update", "read"));
        var second = Map.of("rsid", "different-id", "rsname", "cache-records",
                "scopes", List.of("read"));
        assertThat(convert(Map.of("permissions", List.of(first, second))))
                .containsExactly("PERM_CACHE_READ", "PERM_CACHE_UPDATE");
    }

    @Test
    void doesNotFallBackToRolesTopLevelScopesOrResourceIds() {
        var jwt = token()
                .claim("realm_access", Map.of("roles", List.of("legacy:update")))
                .claim("resource_access", Map.of("cacher-api", Map.of("roles", List.of("legacy:update"))))
                .claim("scope", "cache-records#update PERM_CACHE_UPDATE")
                .claim("authorization", Map.of("permissions", List.of(
                        Map.of("rsid", "cache-records", "scopes", List.of("update")))))
                .build();
        assertThat(converter.convert(jwt)).isEmpty();
    }

    @Test
    void missingAuthorizationGrantsNothing() {
        assertThat(converter.convert(token().build())).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("malformedAuthorization")
    void malformedClaimStructuresGrantNothing(Object authorization) {
        assertThat(convert(authorization)).isEmpty();
    }

    static Stream<Object> malformedAuthorization() {
        return Stream.of(
                "cache-records#update",
                List.of(permission("cache-records", "update")),
                Map.of(),
                Map.of("permissions", "cache-records#update"),
                Map.of("permissions", permission("cache-records", "update")),
                Map.of("permissions", Arrays.asList(null, "update", 1)),
                Map.of("permissions", List.of(Map.of("scopes", List.of("update")))),
                Map.of("permissions", List.of(Map.of("rsname", 42, "scopes", List.of("update")))),
                Map.of("permissions", List.of(Map.of("rsname", "cache-records"))),
                Map.of("permissions", List.of(Map.of("rsname", "cache-records", "scopes", "update"))),
                Map.of("permissions", List.of(Map.of("rsname", "cache-records", "scopes", Map.of("update", true)))),
                Map.of("permissions", List.of(Map.of("rsname", "cache-records", "scopes", Arrays.asList(null, 42)))));
    }

    @Test
    void malformedEntriesDoNotGrantPermissionsOrDiscardOtherValidEntries() {
        assertThat(convert(Map.of("permissions", Arrays.asList(
                null,
                "cache-records#update",
                Map.of("rsname", "cache-records", "scopes", Arrays.asList(null, 42, "read", "unknown")),
                permission("cache-records", "reject")))))
                .containsExactly("PERM_CACHE_READ", "PERM_CACHE_REJECT");
    }

    private List<String> convert(Object authorization) {
        return converter.convert(token().claim("authorization", authorization).build()).stream()
                .map(GrantedAuthority::getAuthority).toList();
    }

    private static Map<String, Object> permission(String resource, String scope) {
        return Map.of("rsname", resource, "scopes", List.of(scope));
    }

    private static Jwt.Builder token() {
        // Unit-test claim mapping only; authentication validates signed tokens in the later migration stage.
        return Jwt.withTokenValue("converter-unit-test").header("alg", "RS256").subject("test-user");
    }
}
