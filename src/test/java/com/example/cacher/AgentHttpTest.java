package com.example.cacher;

import com.example.cacher.agent.AgentModel;
import com.example.cacher.agent.security.AgentPermission;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.net.*;
import java.net.http.*;
import java.time.Instant;
import java.util.*;
import tools.jackson.databind.json.JsonMapper;
import static com.example.cacher.agent.security.AgentPermission.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "cacher.agent.enabled=true", "cacher.cleanup.enabled=false",
    "spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.datasource.url=jdbc:h2:mem:agent;MODE=MSSQLServer;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver","spring.datasource.username=sa","spring.datasource.password="
})
class AgentHttpTest {
    static final TestOidcServer oidc=new TestOidcServer();
    @DynamicPropertySource static void jwtProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> oidc.issuer);
        registry.add("spring.security.oauth2.resourceserver.jwt.audiences[0]", () -> "cacher-api");
    }
    @AfterAll static void closeIssuer() { oidc.close(); }
    @LocalServerPort int port;
    @MockitoBean AgentModel model;
    @org.springframework.beans.factory.annotation.Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    final JsonMapper mapper=new JsonMapper();
    HttpClient client;
    @BeforeEach void openClient() { client=HttpClient.newHttpClient(); }
    @AfterEach void closeClient() { client.close(); }
    HttpRequest.Builder request(String path) { return HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/v1/agent"+path)); }
    HttpResponse<String> get(String path, String token) throws Exception {
        var builder=request(path).GET();
        if (token!=null) builder.header("Authorization","Bearer "+token);
        return client.send(builder.build(),HttpResponse.BodyHandlers.ofString());
    }
    HttpResponse<String> post(String path,String token,String body) throws Exception {
        return client.send(request(path).header("Authorization","Bearer "+token).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
    }
    String create(String token,String domain) throws Exception {
        var response=post("/conversations",token,mapper.createObjectNode().put("domain",domain).toString());
        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
        return mapper.readTree(response.body()).path("id").asText();
    }

    @Test void wizardEndpointValidatesNestedChoicesAndUsesRptPermissions() throws Exception {
        String reader=oidc.token("reader",CACHE_READ), maker=oidc.token("maker",CACHE_READ,CACHE_UPDATE);
        String id=UUID.randomUUID().toString();
        String body="""
            {"operationId":"%s","client":{"create":{"code":"HTTP_WIZARD","name":"Wizard"}},
             "externalService":{"create":{"code":"HTTP_WIZARD","name":"Wizard","url":"http://localhost:9090/query"}},
             "usage":{"create":{"cacheSeconds":60}},"requestPattern":{"create":{"itemPath":"id"}},
             "responsePattern":{"create":{"itemPath":"result","itemPathValues":["OK"]}}}
            """.formatted(id);
        assertThat(get("/cache-wizard/"+id,null).statusCode()).isEqualTo(401);
        assertThat(post("/cache-wizard",reader,body).statusCode()).isEqualTo(403);
        assertThat(post("/cache-wizard",maker,body.replace("\"cacheSeconds\":60","\"cacheSeconds\":-1")).statusCode()).isEqualTo(400);
        assertThat(post("/cache-wizard",maker,body.replace("\"code\":\"HTTP_WIZARD\"","\"code\":\"\"")).statusCode()).isEqualTo(400);
        assertThat(post("/cache-wizard",maker,body.replace("\"client\":{","\"client\":{\"existing\":{\"id\":1,\"version\":0},")).statusCode()).isEqualTo(400);
        var saved=post("/cache-wizard",maker,body);
        assertThat(saved.statusCode()).isEqualTo(202);
        assertThat(mapper.readTree(saved.body()).path("operationId").asText()).isEqualTo(id);
        assertThat(mapper.readTree(saved.body()).path("status").asText()).isEqualTo("PENDING_APPROVAL");
        assertThat(post("/cache-wizard",maker,body).body()).isEqualTo(saved.body());
        assertThat(get("/cache-wizard/"+id,maker).body()).isEqualTo(saved.body());
        assertThat(get("/cache-wizard/"+id,reader).statusCode()).isEqualTo(403);
        assertThat(get("/cache-wizard/"+id,oidc.token("other-maker",CACHE_READ,CACHE_UPDATE)).statusCode()).isEqualTo(404);
        assertThat(mapper.readTree(get("/clients?code=HTTP_WIZARD",maker).body()).path("content").isEmpty()).isTrue();
        assertThat(post("/change-requests/"+id+"/approve",oidc.token("maker",CACHE_READ,CACHE_UPDATE,CACHE_APPROVE),"{\"version\":0}").statusCode()).isEqualTo(403);
        approveDefinition(saved);
        assertThat(get("/clients?code=HTTP_WIZARD",maker).body()).contains("HTTP_WIZARD");
        assertThat(mapper.readTree(get("/cache-wizard/"+id,maker).body()).path("status").asText()).isEqualTo("APPROVED");
        var listed=get("/change-requests?operationType=CACHE_WIZARD&sortBy=operationType&direction=ASC",maker);
        assertThat(listed.statusCode()).isEqualTo(200);
        assertThat(listed.body()).contains("CACHE_WIZARD");
        assertThat(post("/cache-wizard",maker,body.replace("\"cacheSeconds\":60","\"cacheSeconds\":61")).statusCode()).isEqualTo(409);
    }
    @Test void approvalAndRejectionReturnTheVerifiedKeycloakUsernameAndKeepItOnReplay() throws Exception {
        String maker=oidc.token("review-username-maker",CACHE_READ,CACHE_UPDATE);
        String subject="a3a24d10-75c0-4244-96be-3469ce73a177";
        var grants=Arrays.stream(AgentPermission.values()).map(permission->Map.of("rsname",permission.resourceName(),"scopes",List.of(permission.scope()))).toList();
        String checker=oidc.token(builder->builder.subject(subject).claim("preferred_username","onayci").claim("name","Full Display Name")
            .claim("authorization",Map.of("permissions",grants)));
        String renamedChecker=oidc.token(builder->builder.subject(subject).claim("preferred_username","renamed-checker")
            .claim("authorization",Map.of("permissions",grants)));
        for(String action:List.of("approve","reject")) {
            var pending=post("/clients",maker,"{\"code\":\"HTTP_REVIEW_"+action+"\",\"name\":\"Review username\"}");
            assertThat(pending.statusCode()).as(pending.body()).isEqualTo(202);
            String id=mapper.readTree(pending.body()).path("requestId").asText();
            String path="/change-requests/"+id,body="{\"version\":0,\"comment\":\"İncelendi\"}";
            var response=post(path+"/"+action,checker,body);
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
            var decision=mapper.readTree(response.body());
            assertThat(decision.path("reviewerUsername").asText()).isEqualTo("onayci");
            assertThat(decision.path("reviewerSubject").asText()).isEqualTo(subject);
            assertThat(jdbc.queryForObject("SELECT reviewer_username FROM cache_change WHERE id=?",String.class,id)).isEqualTo("onayci");
            assertThat(mapper.readTree(get(path,maker).body()).path("reviewerUsername").asText()).isEqualTo("onayci");
            var replay=post(path+"/"+action,renamedChecker,body);
            assertThat(replay.statusCode()).as(replay.body()).isEqualTo(200);
            assertThat(mapper.readTree(replay.body()).path("reviewerUsername").asText()).isEqualTo("onayci");
        }
    }
    void approveDefinition(HttpResponse<String> submission) throws Exception {
        var payload=mapper.readTree(submission.body());
        String checker=oidc.token("definition-checker",CACHE_READ,CACHE_UPDATE,CACHE_APPROVE,CACHE_REJECT);
        var response=post("/change-requests/"+payload.path("requestId").asText()+"/approve",checker,"{\"version\":0}");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(mapper.readTree(response.body()).path("request").path("status").asText()).isEqualTo("APPROVED");
    }
    @Test void requestPatternEndpointsValidateInputAndEnforcePermissions() throws Exception {
        String reader=oidc.token("reader",CACHE_READ), maker=oidc.token("maker",CACHE_READ,CACHE_UPDATE);
        assertThat(get("/request-patterns",null).statusCode()).isEqualTo(401);
        assertThat(get("/request-patterns",reader).statusCode()).isEqualTo(200);
        assertThat(get("/request-patterns/options",reader).statusCode()).isEqualTo(200);
        String body="{\"clientId\":1,\"externalServiceId\":1,\"itemPath\":\"a + b\",\"version\":0}";
        assertThat(post("/request-patterns",reader,body).statusCode()).isEqualTo(403);
        assertThat(post("/request-patterns",maker,"{}").statusCode()).isEqualTo(400);
        assertThat(post("/request-patterns",maker,body.replace("a + b","a +")).statusCode()).isEqualTo(400);
        for(String method:List.of("PUT","DELETE")) {
            assertThat(client.send(request("/request-patterns/999999?version=0").header("Authorization","Bearer "+reader)
                .header("Content-Type","application/json").method(method,HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(403);
        }
    }
    @Test void responsePatternEndpointsValidateInputAndEnforcePermissions() throws Exception {
        String reader=oidc.token("reader",CACHE_READ), maker=oidc.token("maker",CACHE_READ,CACHE_UPDATE);
        assertThat(get("/response-patterns",null).statusCode()).isEqualTo(401);
        assertThat(get("/response-patterns",reader).statusCode()).isEqualTo(200);
        assertThat(get("/response-patterns/options",reader).statusCode()).isEqualTo(200);
        String body="{\"clientId\":1,\"externalServiceId\":1,\"itemPathValues\":[\"OK|AKTIF\"],\"itemPath\":\"a + b\",\"version\":0}";
        assertThat(post("/response-patterns",reader,body).statusCode()).isEqualTo(403);
        assertThat(post("/response-patterns",maker,"{}").statusCode()).isEqualTo(400);
        assertThat(post("/response-patterns",maker,body.replace("a + b","a +")).statusCode()).isEqualTo(400);
        for(String method:List.of("PUT","DELETE")) {
            assertThat(client.send(request("/response-patterns/999999?version=0").header("Authorization","Bearer "+reader)
                .header("Content-Type","application/json").method(method,HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(403);
        }
    }
    @Test void clientAndServiceDeletionEndpointsRejectUsedRecordsBeforeQueuingApproval() throws Exception {
        jdbc.update("INSERT INTO client_system(code,name) VALUES ('DELETE_HTTP_CLIENT','Client')");
        jdbc.update("INSERT INTO external_service(code,url) VALUES ('DELETE_HTTP_SERVICE','http://localhost:9090/query')");
        long clientId=jdbc.queryForObject("SELECT id FROM client_system WHERE code='DELETE_HTTP_CLIENT'",Long.class);
        long serviceId=jdbc.queryForObject("SELECT id FROM external_service WHERE code='DELETE_HTTP_SERVICE'",Long.class);
        jdbc.update("INSERT INTO service_usage(client_system_id,external_service_id,retention_interval_duration) VALUES (?,?,60)",clientId,serviceId);
        String maker=oidc.token("definition-delete-maker",CACHE_READ,CACHE_UPDATE),reader=oidc.token("definition-delete-reader",CACHE_READ);
        String clientKey=UUID.randomUUID().toString(),serviceKey=UUID.randomUUID().toString();
        Object[][] targets={{"/clients/"+clientId,"client_system",clientId,"CLIENT_IN_USE",clientKey},
            {"/external-services/"+serviceId,"external_service",serviceId,"SERVICE_IN_USE",serviceKey}};
        for(var target:targets) {
            String path=target[0]+"?version=0",key=(String)target[4];
            var denied=client.send(request(path).header("Authorization","Bearer "+reader).DELETE().build(),HttpResponse.BodyHandlers.ofString());
            assertThat(denied.statusCode()).isEqualTo(403);
            var blocked=client.send(request(path).header("Authorization","Bearer "+maker).header("X-Operation-Id",key).DELETE().build(),HttpResponse.BodyHandlers.ofString());
            assertThat(blocked.statusCode()).as(blocked.body()).isEqualTo(409);
            assertThat(mapper.readTree(blocked.body()).path("code").asText()).isEqualTo((String)target[3]);
            assertThat(mapper.readTree(blocked.body()).path("detail").asText()).contains("bayatlama");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cache_change WHERE id=?",Integer.class,key)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM "+target[1]+" WHERE id=?",Integer.class,target[2])).isEqualTo(1);
        }
        jdbc.update("DELETE FROM service_usage WHERE client_system_id=? AND external_service_id=?",clientId,serviceId);
        for(var target:targets) {
            var pending=client.send(request(target[0]+"?version=0").header("Authorization","Bearer "+maker).header("X-Operation-Id",(String)target[4]).DELETE().build(),HttpResponse.BodyHandlers.ofString());
            assertThat(pending.statusCode()).as(pending.body()).isEqualTo(202);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM "+target[1]+" WHERE id=?",Integer.class,target[2])).isEqualTo(1);
            var replay=client.send(request(target[0]+"?version=0").header("Authorization","Bearer "+maker).header("X-Operation-Id",(String)target[4]).DELETE().build(),HttpResponse.BodyHandlers.ofString());
            assertThat(replay.body()).isEqualTo(pending.body());
            approveDefinition(pending);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM "+target[1]+" WHERE id=?",Integer.class,target[2])).isZero();
        }
    }
    @Test void usageDeletionEndpointChecksRelationsBeforeQueuingApproval() throws Exception {
        jdbc.update("INSERT INTO client_system(code,name) VALUES ('DELETE_HTTP_PORTAL','Portal')");
        jdbc.update("INSERT INTO external_service(code,url) VALUES ('DELETE_HTTP_MERSIS','http://localhost:9090/query')");
        jdbc.update("INSERT INTO service_usage(client_system_id,external_service_id,retention_interval_duration) SELECT c.id,s.id,60 FROM client_system c CROSS JOIN external_service s WHERE c.code='DELETE_HTTP_PORTAL' AND s.code='DELETE_HTTP_MERSIS'");
        long id=jdbc.queryForObject("SELECT u.id FROM service_usage u JOIN client_system c ON c.id=u.client_system_id WHERE c.code='DELETE_HTTP_PORTAL'",Long.class);
        jdbc.update("INSERT INTO cache_definition(service_usage_id) VALUES (?)",id);
        jdbc.update("INSERT INTO response_cache(service_usage_id) VALUES (?)",id);
        String maker=oidc.token("usage-delete-maker",CACHE_READ,CACHE_UPDATE),key=UUID.randomUUID().toString();
        String path="/service-usages/"+id+"?version=0";
        var blocked=client.send(request(path).header("Authorization","Bearer "+maker).header("X-Operation-Id",key).DELETE().build(),HttpResponse.BodyHandlers.ofString());
        assertThat(blocked.statusCode()).as(blocked.body()).isEqualTo(409);
        var problem=mapper.readTree(blocked.body());
        assertThat(problem.path("code").asText()).isEqualTo("USAGE_IN_USE");
        assertThat(problem.path("detail").asText()).contains("response_cache","cache_definition");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cache_change WHERE id=?",Integer.class,key)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM service_usage WHERE id=?",Integer.class,id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM response_cache WHERE service_usage_id=?",Integer.class,id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cache_definition WHERE service_usage_id=?",Integer.class,id)).isEqualTo(1);
        jdbc.update("DELETE FROM response_cache WHERE service_usage_id=?",id);
        jdbc.update("DELETE FROM cache_definition WHERE service_usage_id=?",id);
        var pending=client.send(request(path).header("Authorization","Bearer "+maker).header("X-Operation-Id",key).DELETE().build(),HttpResponse.BodyHandlers.ofString());
        assertThat(pending.statusCode()).as(pending.body()).isEqualTo(202);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM service_usage WHERE id=?",Integer.class,id)).isEqualTo(1);
        approveDefinition(pending);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM service_usage WHERE id=?",Integer.class,id)).isZero();
    }
    @Test void usageEndpointsValidateInputAndEnforceWritePermission() throws Exception {
        String reader=oidc.token("reader",CACHE_READ);
        String maker=oidc.token("maker",CACHE_READ,CACHE_UPDATE);
        assertThat(get("/service-usages",null).statusCode()).isEqualTo(401);
        assertThat(get("/service-usages",reader).statusCode()).isEqualTo(200);
        assertThat(post("/service-usages",reader,"{\"clientId\":1,\"externalServiceId\":1,\"cacheSeconds\":60}").statusCode()).isEqualTo(403);
        assertThat(post("/service-usages",maker,"{\"clientId\":1,\"externalServiceId\":1,\"cacheSeconds\":-1}").statusCode()).isEqualTo(400);
        assertThat(post("/service-usages",maker,"{\"clientId\":1,\"externalServiceId\":1,\"cacheSeconds\":60,\"connectTimeout\":-5}").statusCode()).isEqualTo(400);
    }
    @Test void clientEndpointsValidateAndAuthorizeAllMutations() throws Exception {
        String reader=oidc.token("reader",CACHE_READ), maker=oidc.token("maker",CACHE_READ,CACHE_UPDATE);
        assertThat(get("/clients",null).statusCode()).isEqualTo(401);
        assertThat(get("/clients",reader).statusCode()).isEqualTo(200);
        assertThat(post("/clients",reader,"{\"code\":\"WEB\",\"name\":\"Web\"}").statusCode()).isEqualTo(403);
        for(String body : List.of("{}", "{\"code\":\"  \",\"name\":\"X\"}", "{\"code\":\"X\",\"name\":\" \"}",
                "{\"code\":\""+"X".repeat(65)+"\",\"name\":\"X\"}")) {
            assertThat(post("/clients",maker,body).statusCode()).isEqualTo(400);
        }
        var created=post("/clients",maker,"{\"code\":\"WEB\",\"name\":\"Web\"}");
        assertThat(created.statusCode()).isEqualTo(202);
        assertThat(mapper.readTree(get("/clients?code=WEB",maker).body()).path("content").isEmpty()).isTrue();
        approveDefinition(created);
        var row=mapper.readTree(get("/clients?code=WEB",maker).body()).path("content").get(0);
        String path="/clients/"+row.path("id").asLong();
        String body="{\"code\":\"WEB\",\"name\":\"New name\",\"version\":"+row.path("version").asLong()+"}";
        for(String method:List.of("PUT","DELETE")) {
            var denied=client.send(request(path+"?version="+row.path("version").asLong()).header("Authorization","Bearer "+reader)
                    .header("Content-Type","application/json").method(method,HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
            assertThat(denied.statusCode()).isEqualTo(403);
        }
        var updated=client.send(request(path).header("Authorization","Bearer "+maker).header("Content-Type","application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
        assertThat(updated.statusCode()).isEqualTo(202);
        assertThat(get("/clients?code=WEB",maker).body()).doesNotContain("New name");
        approveDefinition(updated);
        long version=mapper.readTree(get("/clients?code=WEB",maker).body()).path("content").get(0).path("version").asLong();
        var deleted=client.send(request(path+"?version="+version).header("Authorization","Bearer "+maker).DELETE().build(),HttpResponse.BodyHandlers.ofString());
        assertThat(deleted.statusCode()).isEqualTo(202);
        assertThat(mapper.readTree(get("/clients?code=WEB",maker).body()).path("content").isEmpty()).isFalse();
        approveDefinition(deleted);
        assertThat(mapper.readTree(get("/clients?code=WEB",maker).body()).path("content").isEmpty()).isTrue();
    }
    @Test void externalServiceEndpointsValidateAndAuthorizeAllMutations() throws Exception {
        String reader=oidc.token("reader",CACHE_READ), maker=oidc.token("maker",CACHE_READ,CACHE_UPDATE);
        assertThat(get("/external-services",null).statusCode()).isEqualTo(401);
        assertThat(get("/external-services",reader).statusCode()).isEqualTo(200);
        assertThat(post("/external-services",reader,"{\"code\":\"WEB\",\"url\":\"http://localhost:9090/query\",\"name\":\"Web\"}").statusCode()).isEqualTo(403);
        for(String body : List.of("{}", "{\"code\":\"  \",\"url\":\"http://localhost:9090/query\",\"name\":\"X\"}", "{\"code\":\"X\",\"url\":\"http://localhost:9090/query\",\"name\":\" \"}",
                "{\"code\":\""+"X".repeat(65)+"\",\"url\":\"http://localhost:9090/query\",\"name\":\"X\"}")) {
            assertThat(post("/external-services",maker,body).statusCode()).isEqualTo(400);
        }
        var created=post("/external-services",maker,"{\"code\":\"WEB\",\"url\":\"http://localhost:9090/query\",\"name\":\"Web\"}");
        assertThat(created.statusCode()).isEqualTo(202);
        assertThat(mapper.readTree(get("/external-services?code=WEB",maker).body()).path("content").isEmpty()).isTrue();
        approveDefinition(created);
        var row=mapper.readTree(get("/external-services?code=WEB",maker).body()).path("content").get(0);
        String path="/external-services/"+row.path("id").asLong();
        String body="{\"code\":\"WEB\",\"url\":\"http://localhost:9090/query\",\"name\":\"New name\",\"version\":"+row.path("version").asLong()+"}";
        for(String method:List.of("PUT","DELETE")) {
            var denied=client.send(request(path+"?version="+row.path("version").asLong()).header("Authorization","Bearer "+reader)
                    .header("Content-Type","application/json").method(method,HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
            assertThat(denied.statusCode()).isEqualTo(403);
        }
        var updated=client.send(request(path).header("Authorization","Bearer "+maker).header("Content-Type","application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
        assertThat(updated.statusCode()).isEqualTo(202);
        assertThat(get("/external-services?code=WEB",maker).body()).doesNotContain("New name");
        approveDefinition(updated);
        long version=mapper.readTree(get("/external-services?code=WEB",maker).body()).path("content").get(0).path("version").asLong();
        var deleted=client.send(request(path+"?version="+version).header("Authorization","Bearer "+maker).DELETE().build(),HttpResponse.BodyHandlers.ofString());
        assertThat(deleted.statusCode()).isEqualTo(202);
        assertThat(mapper.readTree(get("/external-services?code=WEB",maker).body()).path("content").isEmpty()).isFalse();
        approveDefinition(deleted);
        assertThat(mapper.readTree(get("/external-services?code=WEB",maker).body()).path("content").isEmpty()).isTrue();
    }
    @Test void sessionAndPermissionsUseVerifiedTokenWithoutCreatingHttpSession() throws Exception {
        String token=oidc.token("stable-subject",CACHE_READ);
        var response=get("/session",token);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
        assertThat(response.headers().firstValue("Cache-Control").orElse("")).contains("no-store");
        var session=mapper.readTree(response.body());
        assertThat(session.path("subject").asText()).isEqualTo("stable-subject");
        assertThat(session.path("issuer").asText()).isEqualTo(oidc.issuer);
        assertThat(session.path("username").asText()).isEqualTo("Same Display Name");
        assertThat(session.path("expiresAt").asText()).isNotBlank();
        assertThat(session.has("csrfToken")).isFalse();
        assertThat(session.has("csrfHeader")).isFalse();
        var permissions=get("/permissions",token);
        assertThat(permissions.statusCode()).isEqualTo(200);
        assertThat(mapper.readTree(permissions.body())).isEqualTo(mapper.readTree("""
            {"pages":{"cacheOperations":true,"aiChat":true,"approvals":false},
             "operations":{"read":true,"update":false,"approve":false,"reject":false}}
            """));
    }

    @Test void invalidTokensFailSignatureIssuerAudienceTimeAndRequiredClaimValidation() throws Exception {
        var rogueKey=new RSAKeyGenerator(2048).keyID("rogue").generate();
        for (String token : List.of(
                "not-a-jwt", oidc.token(rogueKey,b -> {}),
                oidc.token(b -> b.issuer("http://wrong.example/realm")),
                oidc.token(b -> b.audience("other-api")),
                oidc.token(b -> b.audience(Collections.emptyList())),
                oidc.token(b -> b.expirationTime(Date.from(Instant.now().minusSeconds(120)))),
                oidc.token(b -> b.notBeforeTime(Date.from(Instant.now().plusSeconds(120)))),
                oidc.token(b -> b.expirationTime(null)),
                oidc.token(b -> b.subject(null)),
                oidc.token(b -> b.subject(" ")),
                oidc.token(b -> b.subject("x".repeat(256))))) {
            var response=get("/session",token);
            assertThat(response.statusCode()).as("Invalid token must return 401").isEqualTo(401);
            assertThat(response.body()).contains("UNAUTHORIZED").doesNotContain(token);
            assertThat(response.headers().firstValue("WWW-Authenticate")).contains("Bearer");
        }
        verifyNoInteractions(model);
    }

    @Test void basicCookiesAndQueryStringCannotAuthenticate() throws Exception {
        assertThat(get("/session",null).statusCode()).isEqualTo(401);
        String basic="Basic "+Base64.getEncoder().encodeToString("editor:TestPassword123!".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThat(client.send(request("/session").header("Authorization",basic).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
        String token=oidc.token("editor",AgentPermission.values());
        assertThat(get("/session",token).statusCode()).isEqualTo(200);
        assertThat(get("/session",null).statusCode()).isEqualTo(401);
        assertThat(client.send(request("/session").header("Cookie","JSESSIONID=old-session; access_token="+token).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
        assertThat(get("/session?access_token="+token,null).statusCode()).isEqualTo(401);
    }

    @Test void rolesAndMissingResourceNamesCannotGrantPermissions() throws Exception {
        for (String token : List.of(
                oidc.token(b -> b.claim("realm_access",Map.of("roles",List.of("CACHE_EDITOR","admin")))
                        .claim("scope","legacy:read legacy:update").claim("resource_access",Map.of("cacher-api",Map.of("roles",List.of("legacy:update"))))),
                oidc.token(b -> b.claim("authorization",Map.of("permissions",List.of(Map.of("rsid","uuid","scopes",List.of("read","update")))))),
                oidc.token("only-update",CACHE_UPDATE),
                oidc.token("only-page",CACHE_APPROVE))) {
            assertThat(get("/session",token).statusCode()).isEqualTo(200);
            var denied=post("/conversations",token,"{\"domain\":\"CACHE\"}");
            assertThat(denied.statusCode()).isEqualTo(403);
            assertThat(denied.body()).contains("ACCESS_DENIED");
        }
        String cacheReader=oidc.token("cache-reader",CACHE_READ);
        create(cacheReader,"CACHE");
        assertThat(post("/conversations",cacheReader,"{\"domain\":\"CACHE\"}").statusCode()).isEqualTo(201);
        verifyNoInteractions(model);
    }

    @Test void bearerChatNeedsNoCsrfAndOwnershipUsesSubjectInsteadOfDisplayName() throws Exception {
        String token=oidc.token("alice-sub",AgentPermission.values());
        String other=oidc.token("bob-sub",AgentPermission.values()); // identical preferred_username
        String id=create(token,"CACHE");
        String body=mapper.createObjectNode().put("conversationId",id).put("message","Merhaba").toString();
        when(model.respond(any(),any())).thenReturn(mapper.readTree("{\"output\":[]}"));
        var response=post("/chat",token,body);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
        assertThat(post("/chat",other,body).statusCode()).isEqualTo(404);
        // Same subject can resume with a new token and changed display name.
        String renamed=oidc.token(b -> b.subject("alice-sub").claim("preferred_username","New Name")
                .claim("authorization",Map.of("permissions",List.of(
                        Map.of("rsname","cache-records","scopes",List.of("read","update","approve","reject"))))));
        assertThat(post("/chat",renamed,body).statusCode()).isEqualTo(200);
        String revoked=oidc.token("alice-sub");
        assertThat(post("/chat",revoked,body).statusCode()).isEqualTo(403);
        verify(model,times(2)).respond(any(),any());
        var otherDelete=client.send(request("/conversations/"+id).header("Authorization","Bearer "+other).DELETE().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(otherDelete.statusCode()).isEqualTo(404);
        var ownDelete=client.send(request("/conversations/"+id).header("Authorization","Bearer "+revoked).DELETE().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(ownDelete.statusCode()).isEqualTo(204);
        assertThat(post("/chat",token,body).statusCode()).isEqualTo(404);
        assertThat(post("/chat",token,"{\"message\":\"No ID\"}").statusCode()).isEqualTo(400);
    }

    @Test void directLookupRequiresAuthenticationPermissionsAndAValidBodyWithoutCallingModel() throws Exception {
        String reader=oidc.token("reader",CACHE_READ);
        String body=mapper.createObjectNode().put("clientCode","ERP").put("serviceCode","GIB").put("requestContent","{}").toString();
        assertThat(post("/cache/search","invalid",body).statusCode()).isEqualTo(401);
        assertThat(get("/services",null).statusCode()).isEqualTo(401);
        assertThat(post("/cache/search",oidc.token("none"),body).statusCode()).isEqualTo(403);
        assertThat(post("/cache/search",oidc.token("update-only",CACHE_UPDATE),body).statusCode()).isEqualTo(403);
        assertThat(post("/cache/search",reader,body.replace("GIB","MERSIS")).statusCode()).isEqualTo(404);
        for (String invalid : List.of("{broken", "null", "{} {}", "x".repeat(100001))) {
            var request=mapper.createObjectNode().put("clientCode","ERP").put("serviceCode","GIB").put("requestContent",invalid).toString();
            assertThat(post("/cache/search",reader,request).statusCode()).isEqualTo(400);
        }
        assertThat(post("/cache/search",reader,"{}").statusCode()).isEqualTo(400);
        verifyNoInteractions(model);
    }

    @Test void corsAcceptsOnlyConfiguredOriginsWithoutCookies() throws Exception {
        for (String origin : List.of("http://localhost:5173","http://127.0.0.1:5173")) {
            var preflight=client.send(request("/chat").header("Origin",origin)
                    .header("Access-Control-Request-Method","POST")
                    .header("Access-Control-Request-Headers","authorization,content-type")
                    .method("OPTIONS",HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofString());
            assertThat(preflight.statusCode()).isEqualTo(200);
            assertThat(preflight.headers().firstValue("Access-Control-Allow-Origin")).contains(origin);
            assertThat(preflight.headers().firstValue("Access-Control-Allow-Credentials")).isEmpty();
            var unauthorized=client.send(request("/session").header("Origin",origin).GET().build(),HttpResponse.BodyHandlers.ofString());
            assertThat(unauthorized.statusCode()).isEqualTo(401);
            assertThat(unauthorized.headers().firstValue("Access-Control-Allow-Origin")).contains(origin);
            var denied=client.send(request("/conversations").header("Origin",origin)
                    .header("Authorization","Bearer "+oidc.token("no-permissions")).header("Content-Type","application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"domain\":\"CACHE\"}")).build(),HttpResponse.BodyHandlers.ofString());
            assertThat(denied.statusCode()).isEqualTo(403);
            assertThat(denied.headers().firstValue("Access-Control-Allow-Origin")).contains(origin);
        }
        var denied=client.send(request("/session").header("Origin","https://untrusted.example")
                .header("Authorization","Bearer "+oidc.token("editor")).GET().build(),HttpResponse.BodyHandlers.ofString());
        assertThat(denied.statusCode()).isEqualTo(403);
    }
}
