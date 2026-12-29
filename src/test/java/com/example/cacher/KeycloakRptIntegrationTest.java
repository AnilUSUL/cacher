package com.example.cacher;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;

@Tag("keycloak")
@Testcontainers
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "cacher.agent.enabled=true", "cacher.cleanup.enabled=false",
    "spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.datasource.url=jdbc:h2:mem:keycloak-rpt;MODE=MSSQLServer;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver","spring.datasource.username=sa","spring.datasource.password="
})
class KeycloakRptIntegrationTest {
    @Container static final GenericContainer<?> keycloak=new GenericContainer<>("quay.io/keycloak/keycloak:26.8.1")
            .withExposedPorts(8080)
            .withCopyFileToContainer(MountableFile.forClasspathResource("keycloak/cacher-rpt-test-realm.json"),
                    "/opt/keycloak/data/import/cacher-rpt-test-realm.json")
            .withCommand("start-dev","--import-realm","--hostname-strict=false")
            .waitingFor(Wait.forHttp("/realms/cacher-rpt-test/.well-known/openid-configuration")
                    .forStatusCode(200).withStartupTimeout(Duration.ofMinutes(3)));
    static String issuer() { return "http://"+keycloak.getHost()+":"+keycloak.getMappedPort(8080)+"/realms/cacher-rpt-test"; }
    @DynamicPropertySource static void jwtProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri",KeycloakRptIntegrationTest::issuer);
        registry.add("spring.security.oauth2.resourceserver.jwt.audiences[0]",()->"cacher-api");
    }
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @org.springframework.test.context.bean.override.mockito.MockitoBean com.example.cacher.agent.AgentModel model;
    final JsonMapper mapper=new JsonMapper();
    HttpClient client;

    @BeforeEach void setup() {
        client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        for (String table: new String[]{"cache_change","request_log","response_cache","service_usage","external_service","client_system"})
            jdbc.update("DELETE FROM "+table);
        jdbc.update("INSERT INTO client_system(code,name) VALUES ('TEST','Test')");
        jdbc.update("INSERT INTO external_service(code,url) VALUES ('GIB','http://unused.test'),('MERSIS','http://unused.test')");
        jdbc.update("INSERT INTO service_usage(client_system_id,external_service_id,retention_interval_duration) SELECT c.id,e.id,3600 FROM client_system c CROSS JOIN external_service e");
        jdbc.update("""
            INSERT INTO response_cache(cache_key,response_content,content_type,service_usage_id,created_at)
            SELECT e.code,N'{"initial":true}','application/json',u.id,DATEADD(SECOND,-20,CURRENT_TIMESTAMP)
            FROM service_usage u JOIN external_service e ON e.id=u.external_service_id
            """);
    }
    @AfterEach void cleanup() { client.close(); }

    static String encode(String value) { return URLEncoder.encode(value,StandardCharsets.UTF_8); }
    HttpResponse<String> tokenRequest(String bearer,String body) throws Exception {
        var request=HttpRequest.newBuilder(URI.create(issuer()+"/protocol/openid-connect/token"))
                .timeout(Duration.ofSeconds(20)).header("Content-Type","application/x-www-form-urlencoded");
        if (bearer!=null) request.header("Authorization","Bearer "+bearer);
        return client.send(request.POST(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
    }
    String login(String username) throws Exception {
        // Password grant is limited to this disposable test realm; the real UI must use PKCE.
        String form=Map.of("grant_type","password","client_id","test-login","username",username,"password","KeycloakTest123!")
                .entrySet().stream().map(e->encode(e.getKey())+"="+encode(e.getValue())).collect(Collectors.joining("&"));
        var response=tokenRequest(null,form);
        assertThat(response.statusCode()).as("Test user login").isEqualTo(200);
        return mapper.readTree(response.body()).path("access_token").asText();
    }
    HttpResponse<String> requestRpt(String accessToken,boolean includeNames,String... permissions) throws Exception {
        String form="grant_type="+encode("urn:ietf:params:oauth:grant-type:uma-ticket")
                +"&audience=cacher-api&response_include_resource_name="+includeNames;
        for (String permission:permissions) form+="&permission="+encode(permission);
        return tokenRequest(accessToken,form);
    }
    String rpt(String username,boolean includeNames,String... permissions) throws Exception {
        var response=requestRpt(login(username),includeNames,permissions);
        assertThat(response.statusCode()).as("Keycloak RPT issuance").isEqualTo(200);
        return mapper.readTree(response.body()).path("access_token").asText();
    }
    HttpResponse<String> api(String method,String path,String token,String body) throws Exception {
        var request=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/v1/agent"+path))
                .timeout(Duration.ofSeconds(20)).header("Authorization","Bearer "+token);
        if (body!=null) request.header("Content-Type","application/json");
        return client.send(request.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
    }
    JsonNode read(String path,String token) throws Exception {
        var response=api("GET",path,token,null);
        assertThat(response.statusCode()).isEqualTo(200);
        return mapper.readTree(response.body());
    }


    @ParameterizedTest @ValueSource(strings={"GIB","MERSIS"})
    void realRptSupportsSharedReadAndMakerCheckerFlow(String service) throws Exception {
        long id=jdbc.queryForObject("SELECT id FROM response_cache WHERE cache_key=?",Long.class,service);
        String reader=rpt("reader",true),maker=rpt("maker",true),checker=rpt("checker",true);
        assertThat(read("/services",reader)).isEqualTo(mapper.valueToTree(java.util.List.of("GIB","MERSIS")));
        var permissions=read("/permissions",reader);
        assertThat(permissions.path("operations").path("read").asBoolean()).isTrue();
        assertThat(permissions.path("operations").path("update").asBoolean()).isFalse();
        var before=read("/cache/"+id,reader);
        for(long row:jdbc.queryForList("SELECT id FROM response_cache",Long.class)) assertThat(read("/cache/"+row,reader).path("id").asLong()).isEqualTo(row);
        String body=mapper.createObjectNode().put("cacheId",id).put("version",before.path("version").asLong())
            .put("response","{\"updated\":true}").put("reason","Maker checker integration").toString();
        assertThat(api("POST","/previews",reader,body).statusCode()).isEqualTo(403);
        var created=api("POST","/previews",maker,body); assertThat(created.statusCode()).isEqualTo(200);
        String changeId=mapper.readTree(created.body()).path("id").asText();
        assertThat(api("POST","/previews/"+changeId+"/confirm",checker,"{}").statusCode()).isEqualTo(410);
        assertThat(api("GET","/change-requests/"+changeId,checker,null).statusCode()).isEqualTo(404);
        assertThat(api("POST","/previews/"+changeId+"/submit",checker,"{}").statusCode()).isEqualTo(404);
        var submitted=api("POST","/previews/"+changeId+"/submit",maker,"{}");
        assertThat(submitted.statusCode()).isEqualTo(200);
        long version=mapper.readTree(submitted.body()).path("request").path("version").asLong();
        assertThat(read("/cache/"+id,reader).path("content")).isEqualTo(before.path("content"));
        assertThat(read("/change-requests?view=MINE",maker).path("totalElements").asLong()).isEqualTo(1);
        assertThat(api("GET","/change-requests?view=REVIEW",maker,null).statusCode()).isEqualTo(403);
        assertThat(read("/change-requests?view=REVIEW&status=PENDING_APPROVAL",checker).path("totalElements").asLong()).isEqualTo(1);
        String decision=mapper.createObjectNode().put("version",version).put("comment","Uygun").toString();
        assertThat(api("POST","/change-requests/"+changeId+"/approve",maker,decision).statusCode()).isEqualTo(403);
        String narrowed=rpt("checker",true,"cache-records#read","cache-records#update");
        assertThat(api("POST","/change-requests/"+changeId+"/approve",narrowed,decision).statusCode()).isEqualTo(403);
        assertThat(api("POST","/change-requests/"+changeId+"/approve",checker,"{}").statusCode()).isEqualTo(400);
        var approved=api("POST","/change-requests/"+changeId+"/approve",checker,decision);
        assertThat(approved.statusCode()).isEqualTo(200);
        assertThat(mapper.readTree(approved.body()).path("request").path("status").asText()).isEqualTo("APPROVED");
        assertThat(api("POST","/change-requests/"+changeId+"/approve",checker,decision).statusCode()).isEqualTo(200);
        var after=read("/cache/"+id,reader);
        assertThat(after.path("content").asText()).isEqualTo("{\"updated\":true}");
        assertThat(after.path("version").asLong()).isEqualTo(before.path("version").asLong()+1);
        assertThat(after.path("createdAt")).isEqualTo(before.path("createdAt"));
        assertThat(after.path("ttlSeconds")).isEqualTo(before.path("ttlSeconds"));
        assertThat(jdbc.queryForObject("SELECT actor FROM cache_change",String.class)).isEqualTo(read("/session",maker).path("subject").asText());
        assertThat(jdbc.queryForObject("SELECT reviewer_subject FROM cache_change",String.class)).isEqualTo(read("/session",checker).path("subject").asText());
        org.mockito.Mockito.verifyNoInteractions(model);
    }
    @Test void checkerCannotReviewOwnRequestAndRejectionDoesNotWriteCache() throws Exception {
        long id=jdbc.queryForObject("SELECT id FROM response_cache WHERE cache_key='GIB'",Long.class);
        String owner=rpt("checker",true),other=rpt("checker2",true);
        var before=read("/cache/"+id,owner);
        String body=mapper.createObjectNode().put("cacheId",id).put("version",0).put("response","{}").put("reason","Test").toString();
        var created=api("POST","/previews",owner,body);
        String changeId=mapper.readTree(created.body()).path("id").asText();
        var submitted=api("POST","/previews/"+changeId+"/submit",owner,"{}");
        long version=mapper.readTree(submitted.body()).path("request").path("version").asLong();
        String decision=mapper.createObjectNode().put("version",version).put("comment","Eksik bilgi").toString();
        for(String action:java.util.List.of("approve","reject")) {
            var self=api("POST","/change-requests/"+changeId+"/"+action,owner,decision);
            assertThat(self.statusCode()).isEqualTo(403);
            assertThat(mapper.readTree(self.body()).path("code").asText()).isEqualTo("SELF_REVIEW_FORBIDDEN");
        }
        assertThat(api("POST","/change-requests/"+changeId+"/reject",other,"{\"version\":"+version+"}").statusCode()).isEqualTo(400);
        assertThat(api("POST","/change-requests/"+changeId+"/reject",other,decision).statusCode()).isEqualTo(200);
        assertThat(read("/cache/"+id,owner)).isEqualTo(before);
        assertThat(api("GET","/change-requests?size=101",other,null).statusCode()).isEqualTo(400);
    }
    @Test void changedScopeCannotReuseHistoryAndMissingNamesCannotAuthorize() throws Exception {
        String checker=rpt("checker",true);
        var created=api("POST","/conversations",checker,"{\"domain\":\"OPERATIONS\"}");
        String id=mapper.readTree(created.body()).path("id").asText();
        String narrowed=rpt("checker",true,"cache-records#read");
        var result=api("POST","/chat",narrowed,mapper.createObjectNode().put("conversationId",id).put("message","Devam").toString());
        assertThat(result.statusCode()).isEqualTo(409);
        assertThat(mapper.readTree(result.body()).path("code").asText()).isEqualTo("CONVERSATION_CHANGED");
        String nameless=rpt("checker",false);
        assertThat(read("/permissions",nameless).path("operations").path("read").asBoolean()).isFalse();
        assertThat(api("POST","/conversations",nameless,"{\"domain\":\"OPERATIONS\"}").statusCode()).isEqualTo(403);
        assertThat(requestRpt(login("no-permissions"),true).statusCode()).isEqualTo(403);
        org.mockito.Mockito.verifyNoInteractions(model);
    }
}
