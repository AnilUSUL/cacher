package com.example.cacher;
import com.example.cacher.agent.security.AgentAuthorization;
import org.junit.jupiter.api.*;
import org.springframework.security.access.AccessDeniedException;
import static com.example.cacher.agent.security.AgentPermission.*;
import static org.assertj.core.api.Assertions.*;
class AgentAuthorizationTest {
    final AgentAuthorization authorization=new AgentAuthorization();
    @AfterEach void clear() { TestAgentAuthentication.clear(); }
    @Test void displayNameUsesOnlyKeycloakUsernameAndNeverFallsBackToSubject() {
        var jwt=org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test").header("alg","RS256")
                .subject("opaque-subject").issuer(TestAgentAuthentication.ISSUER);
        java.util.function.Consumer<org.springframework.security.oauth2.jwt.Jwt> use=value ->
            org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(value,java.util.List.of()));
        use.accept(jwt.claim("preferred_username","maker").claim("name","Anıl Usul").build());
        assertThat(authorization.displayName()).isEqualTo("maker");
        assertThat(authorization.owner().subject()).isEqualTo("opaque-subject");
        use.accept(jwt.claim("name"," ").claim("given_name","Anıl").claim("family_name","Usul").build());
        assertThat(authorization.displayName()).isEqualTo("maker");
        use.accept(jwt.claim("given_name","").claim("family_name","").build());
        assertThat(authorization.displayName()).isEqualTo("maker");
        use.accept(jwt.claim("name","Anıl Usul").claim("preferred_username","").build());
        assertThat(authorization.displayName()).isNull();
    }
    @Test void permissionsRequireReadUpdateAndIndependentDecisionScopes() {
        for(var only:java.util.List.of(CACHE_UPDATE,CACHE_APPROVE,CACHE_REJECT)) {
            TestAgentAuthentication.permissions("user",only);
            assertThat(authorization.canRead()).isFalse(); assertThat(authorization.canUpdate()).isFalse();
            assertThat(authorization.canReview()).isFalse();
        }
        TestAgentAuthentication.permissions("user",CACHE_READ,CACHE_APPROVE);
        assertThat(authorization.canApprove()).isFalse();
        TestAgentAuthentication.permissions("user",CACHE_READ,CACHE_UPDATE);
        assertThat(authorization.canUpdate()).isTrue(); assertThat(authorization.canReview()).isFalse();
        TestAgentAuthentication.permissions("user",CACHE_READ,CACHE_UPDATE,CACHE_APPROVE);
        assertThat(authorization.canApprove()).isTrue(); assertThat(authorization.canReject()).isFalse();
        TestAgentAuthentication.permissions("user",CACHE_READ,CACHE_UPDATE,CACHE_REJECT);
        assertThat(authorization.canReject()).isTrue(); assertThat(authorization.canApprove()).isFalse();
    }
    @Test void legacyPermissionsRolesAndMissingAuthenticationGrantNothing() {
        assertThat(authorization.canRead()).isFalse();
        TestAgentAuthentication.authorities("user","ROLE_ADMIN","PERM_LEGACY_READ","PERM_LEGACY_UPDATE","PERM_PAGE_CACHE_VIEW");
        assertThatThrownBy(authorization::requireRead).isInstanceOf(AccessDeniedException.class);
        TestAgentAuthentication.all("user");
        assertThatThrownBy(() -> authorization.requireActor("other")).isInstanceOf(AccessDeniedException.class);
    }
}
