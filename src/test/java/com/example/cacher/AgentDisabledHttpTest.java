package com.example.cacher;

import com.example.cacher.agent.security.AgentPermission;
import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "cacher.agent.enabled=false", "cacher.cleanup.enabled=false",
    "spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.datasource.url=jdbc:h2:mem:agent-disabled;MODE=MSSQLServer;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver","spring.datasource.username=sa","spring.datasource.password="
})
class AgentDisabledHttpTest {
    static final TestOidcServer oidc=new TestOidcServer();
    @DynamicPropertySource static void jwtProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri",()->oidc.issuer);
    }
    @AfterAll static void closeIssuer() { oidc.close(); }
    @LocalServerPort int port;

    @Test void disabledAgentDeniesEvenAValidFullyAuthorizedToken() throws Exception {
        String token=oidc.token("authorized-user",AgentPermission.values());
        try (var client=HttpClient.newHttpClient()) {
            for (String path:new String[]{"/session","/permissions","/cache/1","/conversations","/chat","/previews","/previews/id/confirm"}) {
                for (String method:new String[]{"GET","POST","DELETE"}) {
                    var request=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/v1/agent"+path))
                            .header("Authorization","Bearer "+token).header("Content-Type","application/json")
                            .method(method,HttpRequest.BodyPublishers.ofString("{}")).build();
                    var response=client.send(request,HttpResponse.BodyHandlers.ofString());
                    assertThat(response.statusCode()).as(method+" "+path).isEqualTo(403);
                    assertThat(response.body()).contains("ACCESS_DENIED");
                    assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
                }
            }
        }
    }
}
