package com.example.cacher;
import com.example.cacher.dto.ProxyRequest;
import com.example.cacher.service.ProxyService;
import com.example.cacher.exception.ProxyException;
import com.example.cacher.entity.*;
import com.example.cacher.repository.*;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;
import static com.example.cacher.agent.security.AgentPermission.*;
import org.springframework.security.access.AccessDeniedException;
abstract class AbstractProxyIntegrationTest {
    @Autowired ProxyService proxy;
    @Autowired com.example.cacher.service.CacheWizardService wizard;
    @Autowired com.example.cacher.service.ServiceUsageAdminService usageAdmin;
    @Autowired com.example.cacher.service.ClientSystemAdminService clientAdmin;
    @Autowired com.example.cacher.service.RequestPatternAdminService requestPatternAdmin;
    @Autowired com.example.cacher.service.ResponsePatternAdminService responsePatternAdmin;
    @Autowired com.example.cacher.service.ExternalServiceAdminService serviceAdmin;
    @Autowired com.example.cacher.agent.CacheEditorService editor;
    @Autowired com.example.cacher.agent.ChangeRequestService changeRequests;
    @Autowired com.example.cacher.service.CacheCleanupBatchService cleanupBatch;
    @Autowired com.example.cacher.service.CacheCleanupService cleanup;
    @Autowired JdbcTemplate jdbc;
    @Autowired com.example.cacher.repository.RequestLogRepository logs;
    @Autowired ExternalSystemRepository externalSystems;
    @Autowired CacheDefinitionRepository cacheDefinitions;
    @Autowired RequestKeyPatternRepository requestPatterns;
    @Autowired ResponseKeyPatternRepository responsePatterns;
    @Autowired ResponseItemPathValueRepository responseValues;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;
    @jakarta.persistence.PersistenceContext jakarta.persistence.EntityManager entityManager;
    @LocalServerPort int port;
    private final JsonMapper mapper = new JsonMapper();
    protected final AtomicInteger calls = new AtomicInteger();
    private HttpServer server;
    private int status;
    private String contentType = "application/json";
    private volatile String upstreamBody;
    private volatile boolean echoBody;
    private volatile String responseBody;
    @BeforeEach void setup() throws Exception {
        TestAgentAuthentication.all("editor");
        jdbc.update("DELETE FROM cache_wizard_operation");
        jdbc.update("DELETE FROM cache_change");
        jdbc.update("DELETE FROM request_log"); jdbc.update("DELETE FROM response_cache");
        jdbc.update("DELETE FROM response_item_path_value"); jdbc.update("DELETE FROM response_key_pattern");
        jdbc.update("DELETE FROM request_key_pattern"); jdbc.update("DELETE FROM cache_definition");
        jdbc.update("DELETE FROM service_usage"); jdbc.update("DELETE FROM external_service"); jdbc.update("DELETE FROM client_system");
        jdbc.update("DELETE FROM external_system");
        status = 200;
        responseBody = "{\"result\":\"başarılı\"}";
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            calls.incrementAndGet(); upstreamBody = new String(exchange.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            byte[] data = (echoBody ? upstreamBody : responseBody).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", contentType);
            exchange.sendResponseHeaders(status, data.length); exchange.getResponseBody().write(data); exchange.close();
        });
        server.start();
        jdbc.update("INSERT INTO client_system(code,name) VALUES ('ERP',N'ERP'), ('CRM',N'CRM')");
        jdbc.update("INSERT INTO external_service(code,url) VALUES ('GIB',?)", "http://127.0.0.1:"+server.getAddress().getPort());
        jdbc.update("INSERT INTO service_usage(client_system_id,external_service_id,retention_interval_duration) SELECT c.id,e.id,60 FROM client_system c CROSS JOIN external_service e");
        configurePatterns("vkn", 1, "result", null);
    }
    @AfterEach void close() { server.stop(0); TestAgentAuthentication.clear(); }
    protected ProxyRequest request() { return new ProxyRequest(mapper.readTree("{\"vkn\":\"123\"}")); }
    protected java.time.LocalDateTime utc(java.time.Instant instant) {
        return java.time.LocalDateTime.ofInstant(instant, java.time.ZoneOffset.UTC);
    }
    protected int count(String table) { return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class); }
    private <T> com.example.cacher.dto.CacheWizardDtos.Selection<T> newChoice(T value) {
        return new com.example.cacher.dto.CacheWizardDtos.Selection<>(null,value);
    }
    private <T> com.example.cacher.dto.CacheWizardDtos.Selection<T> existingChoice(long id,long version) {
        return new com.example.cacher.dto.CacheWizardDtos.Selection<>(new com.example.cacher.dto.CacheWizardDtos.Reference(id,version),null);
    }
    private com.example.cacher.dto.CacheWizardDtos.Input newWizard(String responsePath,java.util.List<String> values) {
        return new com.example.cacher.dto.CacheWizardDtos.Input(java.util.UUID.randomUUID(),
            newChoice(new com.example.cacher.dto.ClientSystemDtos.Input("WIZARD_CLIENT","Wizard client",null)),
            newChoice(new com.example.cacher.dto.ExternalServiceDtos.Input("WIZARD_SERVICE","Wizard service","http://localhost:9090/query",null)),
            newChoice(new com.example.cacher.dto.CacheWizardDtos.Usage(86400L,3000,5000)),
            newChoice(new com.example.cacher.dto.CacheWizardDtos.RequestPattern("kimlikTipi + kimlikNo")),
            newChoice(new com.example.cacher.dto.CacheWizardDtos.ResponsePattern(responsePath,values)));
    }
    private com.example.cacher.dto.CacheWizardDtos.Input existingWizard() {
        var c=clientAdmin.list("ERP",0).content().getFirst();
        var e=serviceAdmin.list("GIB",0).content().getFirst();
        var u=usageAdmin.list(c.id(),e.id(),0).content().getFirst();
        var q=requestPatternAdmin.list(c.id(),e.id(),0).content().getFirst();
        var r=responsePatternAdmin.list(c.id(),e.id(),0).content().getFirst();
        return new com.example.cacher.dto.CacheWizardDtos.Input(java.util.UUID.randomUUID(),
            existingChoice(c.id(),c.version()),existingChoice(e.id(),e.version()),existingChoice(u.id(),u.version()),
            existingChoice(q.id(),q.version()),existingChoice(r.id(),r.version()));
    }
    private com.example.cacher.dto.CacheWizardDtos.Input wizardChanges(com.example.cacher.dto.CacheWizardDtos.Input input,com.example.cacher.dto.CacheWizardDtos.Changes changes) {
        return new com.example.cacher.dto.CacheWizardDtos.Input(input.operationId(),input.client(),input.externalService(),input.usage(),input.requestPattern(),input.responsePattern(),changes);
    }
    @Autowired com.example.cacher.agent.DefinitionChangeService definitionChanges;
    @Test void definitionCreatesArePendingUntilAnotherUserApprovesAndReplaysAreIdempotent() {
        var newClient=clientAdmin.create(new com.example.cacher.dto.ClientSystemDtos.Input("PROPOSAL_CLIENT","Proposal client",null));
        var newService=serviceAdmin.create(new com.example.cacher.dto.ExternalServiceDtos.Input("PROPOSAL_SERVICE","Proposal service","http://localhost:9090",null));
        Object[][] inputs={
            {com.example.cacher.agent.OperationType.CLIENT_DEFINITION,"client_system",new com.example.cacher.dto.ClientSystemDtos.Input("PENDING_CLIENT","Pending client",null)},
            {com.example.cacher.agent.OperationType.EXTERNAL_SERVICE_DEFINITION,"external_service",new com.example.cacher.dto.ExternalServiceDtos.Input("PENDING_SERVICE","Pending service","http://localhost:9090",null)},
            {com.example.cacher.agent.OperationType.STALENESS_DEFINITION,"service_usage",new com.example.cacher.dto.ServiceUsageDtos.Input(newClient.id(),newService.id(),90L,1,2,null)},
            {com.example.cacher.agent.OperationType.REQUEST_TEMPLATE,"request_key_pattern",new com.example.cacher.dto.RequestPatternDtos.Input(newClient.id(),newService.id(),"id",null)},
            {com.example.cacher.agent.OperationType.RESPONSE_TEMPLATE,"response_key_pattern",new com.example.cacher.dto.ResponsePatternDtos.Input(newClient.id(),newService.id(),"result",java.util.List.of("OK"),null)}
        };
        for(var entry:inputs) {
            var type=(com.example.cacher.agent.OperationType)entry[0]; String table=(String)entry[1];
            TestAgentAuthentication.all("maker");
            int before=count(table); var key=java.util.UUID.randomUUID();
            var submitted=definitionChanges.submit(type,com.example.cacher.agent.DefinitionChangeService.Action.CREATE,null,null,entry[2],key);
            assertThat(submitted.status()).isEqualTo(com.example.cacher.agent.ChangeStatus.PENDING_APPROVAL);
            assertThat(count(table)).isEqualTo(before);
            assertThat(definitionChanges.submit(type,com.example.cacher.agent.DefinitionChangeService.Action.CREATE,null,null,entry[2],key)).isEqualTo(submitted);
            var detail=changeRequests.get(submitted.requestId());
            assertThat(detail.request().cacheId()).isNull(); assertThat(detail.request().operationType()).isEqualTo(type);
            assertThat(detail.beforeContent()).isEqualTo("null");
            assertThatThrownBy(()->changeRequests.approve(submitted.requestId(),detail.request().version(),null)).isInstanceOf(ProxyException.class).hasMessageContaining("Kendi");
            TestAgentAuthentication.all("checker");
            assertThat(changeRequests.approve(submitted.requestId(),detail.request().version(),null).request().status()).isEqualTo(com.example.cacher.agent.ChangeStatus.APPROVED);
            assertThat(count(table)).isEqualTo(before+1);
            changeRequests.approve(submitted.requestId(),detail.request().version(),null);
            assertThat(count(table)).isEqualTo(before+1);
        }
    }
    @Test void definitionUpdatesAndDeletesPreserveDataUntilApprovalAndRejectStaleVersions() {
        var client=clientAdmin.create(new com.example.cacher.dto.ClientSystemDtos.Input("PENDING","Before",null));
        TestAgentAuthentication.all("maker");
        var update=definitionChanges.submit(com.example.cacher.agent.OperationType.CLIENT_DEFINITION,com.example.cacher.agent.DefinitionChangeService.Action.UPDATE,
            client.id(),client.version(),new com.example.cacher.dto.ClientSystemDtos.Input("PENDING","After",client.version()),java.util.UUID.randomUUID());
        assertThat(clientAdmin.list("PENDING",0).content().getFirst().name()).isEqualTo("Before");
        TestAgentAuthentication.all("checker");
        changeRequests.approve(update.requestId(),changeRequests.get(update.requestId()).request().version(),null);
        var changed=clientAdmin.list("PENDING",0).content().getFirst(); assertThat(changed.name()).isEqualTo("After");
        TestAgentAuthentication.all("maker");
        var delete=definitionChanges.submit(com.example.cacher.agent.OperationType.CLIENT_DEFINITION,com.example.cacher.agent.DefinitionChangeService.Action.DELETE,
            changed.id(),changed.version(),null,java.util.UUID.randomUUID());
        assertThat(clientAdmin.list("PENDING",0).content()).hasSize(1);
        TestAgentAuthentication.all("checker");
        changeRequests.reject(delete.requestId(),changeRequests.get(delete.requestId()).request().version(),"Keep the client");
        assertThat(clientAdmin.list("PENDING",0).content()).hasSize(1);
        TestAgentAuthentication.all("maker");
        var stale=definitionChanges.submit(com.example.cacher.agent.OperationType.CLIENT_DEFINITION,com.example.cacher.agent.DefinitionChangeService.Action.DELETE,
            changed.id(),changed.version(),null,java.util.UUID.randomUUID());
        clientAdmin.update(changed.id(),new com.example.cacher.dto.ClientSystemDtos.Input("PENDING","Concurrent",changed.version()));
        TestAgentAuthentication.all("checker");
        assertThatThrownBy(()->changeRequests.approve(stale.requestId(),changeRequests.get(stale.requestId()).request().version(),null)).isInstanceOf(ProxyException.class).hasMessageContaining("değişti");
        assertThat(clientAdmin.list("PENDING",0).content().getFirst().name()).isEqualTo("Concurrent");
        assertThat(changeRequests.get(stale.requestId()).request().status()).isEqualTo(com.example.cacher.agent.ChangeStatus.PENDING_APPROVAL);
        var fresh=clientAdmin.list("PENDING",0).content().getFirst();
        TestAgentAuthentication.all("maker");
        var finalDelete=definitionChanges.submit(com.example.cacher.agent.OperationType.CLIENT_DEFINITION,com.example.cacher.agent.DefinitionChangeService.Action.DELETE,
            fresh.id(),fresh.version(),null,java.util.UUID.randomUUID());
        TestAgentAuthentication.all("checker");
        changeRequests.approve(finalDelete.requestId(),changeRequests.get(finalDelete.requestId()).request().version(),null);
        assertThat(clientAdmin.list("PENDING",0).content()).isEmpty();
    }
    @Test void definitionApprovalRejectsChangedDependenciesAndExpiredOrUnauthorizedDecisions() {
        var plan=existingWizard();
        var request=requestPatternAdmin.list(plan.client().existing().id(),plan.externalService().existing().id(),0).content().getFirst();
        TestAgentAuthentication.all("maker");
        var pending=definitionChanges.submit(com.example.cacher.agent.OperationType.REQUEST_TEMPLATE,com.example.cacher.agent.DefinitionChangeService.Action.UPDATE,
            request.id(),request.version(),new com.example.cacher.dto.RequestPatternDtos.Input(request.client().id(),request.externalService().id(),"kimlikNo",request.version()),java.util.UUID.randomUUID());
        TestAgentAuthentication.permissions("unauthorized",CACHE_READ,CACHE_UPDATE);
        assertThatThrownBy(()->changeRequests.approve(pending.requestId(),0,null)).isInstanceOf(AccessDeniedException.class);
        TestAgentAuthentication.all("checker");
        var usage=usageAdmin.list(request.client().id(),request.externalService().id(),0).content().getFirst();
        usageAdmin.update(usage.id(),new com.example.cacher.dto.ServiceUsageDtos.Input(request.client().id(),request.externalService().id(),999L,null,null,usage.version()));
        assertThatThrownBy(()->changeRequests.approve(pending.requestId(),0,null)).isInstanceOf(ProxyException.class);
        assertThat(requestPatternAdmin.list(request.client().id(),request.externalService().id(),0).content().getFirst().itemPath()).isEqualTo("vkn");
        jdbc.update("UPDATE cache_change SET expires_at=? WHERE id=?",utc(java.time.Instant.now().minusSeconds(1)),pending.requestId());
        assertThatThrownBy(()->changeRequests.approve(pending.requestId(),0,null)).isInstanceOf(ProxyException.class).hasMessageContaining("süresi doldu");
    }
    @Test void wizardSubmitsOneRequestAndCreatesAllDefinitionsOnlyAfterApproval() {
        TestAgentAuthentication.all("maker");
        var input=newWizard("result",java.util.List.of("OK"));
        var pending=definitionChanges.submit(com.example.cacher.agent.OperationType.CACHE_WIZARD,com.example.cacher.agent.DefinitionChangeService.Action.WIZARD,null,null,input,input.operationId());
        assertThat(count("client_system")).isEqualTo(2); assertThat(count("cache_wizard_operation")).isZero();
        assertThat(definitionChanges.result(input.operationId())).isEqualTo(pending);
        TestAgentAuthentication.all("checker");
        var approved=changeRequests.approve(pending.requestId(),0,null);
        assertThat(approved.request().operationType()).isEqualTo(com.example.cacher.agent.OperationType.CACHE_WIZARD);
        assertThat(count("client_system")).isEqualTo(3); assertThat(count("cache_wizard_operation")).isEqualTo(1);
        assertThat(count("request_key_pattern")).isEqualTo(3); assertThat(count("response_key_pattern")).isEqualTo(3);
        changeRequests.approve(pending.requestId(),0,null);
        assertThat(count("client_system")).isEqualTo(3);
        TestAgentAuthentication.all("maker");
        assertThat(definitionChanges.result(input.operationId()).status()).isEqualTo(com.example.cacher.agent.ChangeStatus.APPROVED);
        assertThatThrownBy(()->definitionChanges.submit(com.example.cacher.agent.OperationType.CACHE_WIZARD,com.example.cacher.agent.DefinitionChangeService.Action.WIZARD,null,null,existingWizard(),java.util.UUID.randomUUID()))
            .isInstanceOf(ProxyException.class).hasMessageContaining("zaten mevcuttur");
    }
    @Test void wizardSubmissionsRejectTemplateRemovalBeforeCreatingAnApprovalRequest() {
        var input=existingWizard();
        TestAgentAuthentication.all("maker");
        var changes=java.util.List.of(
            new com.example.cacher.dto.CacheWizardDtos.Changes(null,null,null,null,null,java.util.List.of(input.requestPattern().existing()),null),
            new com.example.cacher.dto.CacheWizardDtos.Changes(null,null,null,null,null,null,java.util.List.of(input.responsePattern().existing())));
        for(var change:changes) {
            var plan=wizardChanges(input,change);
            assertThatThrownBy(()->definitionChanges.submit(com.example.cacher.agent.OperationType.CACHE_WIZARD,
                com.example.cacher.agent.DefinitionChangeService.Action.WIZARD,null,null,plan,plan.operationId()))
                .isInstanceOfSatisfying(ProxyException.class,error->{
                    assertThat(error.getStatus()).isEqualTo(org.springframework.http.HttpStatus.BAD_REQUEST);
                    assertThat(error.getCode()).isEqualTo("WIZARD_DELETION_NOT_ALLOWED");
                });
        }
        assertThat(count("cache_change")).isZero();
        assertThat(count("request_key_pattern")).isEqualTo(2);
        assertThat(count("response_key_pattern")).isEqualTo(2);
        assertThat(count("cache_wizard_operation")).isZero();
    }
    @Test void wizardSubmissionsRequireASelectionForBothTemplateSteps() {
        var input=existingWizard();
        TestAgentAuthentication.all("maker");
        var missingRequest=new com.example.cacher.dto.CacheWizardDtos.Input(java.util.UUID.randomUUID(),input.client(),input.externalService(),input.usage(),
            new com.example.cacher.dto.CacheWizardDtos.Selection<com.example.cacher.dto.CacheWizardDtos.RequestPattern>(null,null),input.responsePattern());
        var missingResponse=new com.example.cacher.dto.CacheWizardDtos.Input(java.util.UUID.randomUUID(),input.client(),input.externalService(),input.usage(),input.requestPattern(),
            new com.example.cacher.dto.CacheWizardDtos.Selection<com.example.cacher.dto.CacheWizardDtos.ResponsePattern>(null,null));
        for(var plan:java.util.List.of(missingRequest,missingResponse)) {
            assertThatThrownBy(()->definitionChanges.submit(com.example.cacher.agent.OperationType.CACHE_WIZARD,
                com.example.cacher.agent.DefinitionChangeService.Action.WIZARD,null,null,plan,plan.operationId()))
                .isInstanceOfSatisfying(ProxyException.class,error->assertThat(error.getStatus()).isEqualTo(org.springframework.http.HttpStatus.BAD_REQUEST));
        }
        assertThat(count("cache_change")).isZero();
        assertThat(count("request_key_pattern")).isEqualTo(2);
        assertThat(count("response_key_pattern")).isEqualTo(2);
    }
    @Test void wizardUpdatesSelectedTemplatesOnlyAfterApprovalAndPreservesTheirIds() {
        var base=existingWizard();
        var edits=new com.example.cacher.dto.CacheWizardDtos.Changes(null,null,null,
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>(null,base.requestPattern().existing(),new com.example.cacher.dto.CacheWizardDtos.RequestPattern("kimlikNo"))),
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>(null,base.responsePattern().existing(),new com.example.cacher.dto.CacheWizardDtos.ResponsePattern("islemSonucu",java.util.List.of("OK")))));
        var input=wizardChanges(base,edits);
        TestAgentAuthentication.all("maker");
        var pending=definitionChanges.submit(com.example.cacher.agent.OperationType.CACHE_WIZARD,com.example.cacher.agent.DefinitionChangeService.Action.WIZARD,null,null,input,input.operationId());
        assertThat(jdbc.queryForObject("SELECT item_path FROM request_key_pattern WHERE id=?",String.class,base.requestPattern().existing().id())).isEqualTo("vkn");
        TestAgentAuthentication.all("checker");
        changeRequests.approve(pending.requestId(),0,null);
        assertThat(jdbc.queryForObject("SELECT item_path FROM request_key_pattern WHERE id=?",String.class,base.requestPattern().existing().id())).isEqualTo("kimlikNo");
        assertThat(jdbc.queryForObject("SELECT item_path FROM response_key_pattern WHERE id=?",String.class,base.responsePattern().existing().id())).isEqualTo("islemSonucu");
        assertThat(jdbc.queryForList("SELECT item_path_value FROM response_item_path_value WHERE response_key_pattern=?",String.class,base.responsePattern().existing().id())).containsExactly("OK");
        assertThat(count("request_key_pattern")).isEqualTo(2);
        assertThat(count("response_key_pattern")).isEqualTo(2);
    }
    @Test void wizardApprovalRollsBackAllMutationsWhenLaterRuleApplicationFails() {
        var base=newWizard("result",java.util.List.of("OK"));
        var input=wizardChanges(base,new com.example.cacher.dto.CacheWizardDtos.Changes(null,null,null,
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>("extra",null,new com.example.cacher.dto.CacheWizardDtos.RequestPattern("other"))),null));
        TestAgentAuthentication.all("maker");
        var pending=definitionChanges.submit(com.example.cacher.agent.OperationType.CACHE_WIZARD,com.example.cacher.agent.DefinitionChangeService.Action.WIZARD,null,null,input,input.operationId());
        TestAgentAuthentication.all("checker");
        assertThatThrownBy(()->changeRequests.approve(pending.requestId(),0,null)).isInstanceOf(ProxyException.class);
        assertThat(count("client_system")).isEqualTo(2); assertThat(count("external_service")).isEqualTo(1);
        assertThat(count("cache_wizard_operation")).isZero();
        assertThat(changeRequests.get(pending.requestId()).request().status()).isEqualTo(com.example.cacher.agent.ChangeStatus.PENDING_APPROVAL);
    }
    @Test void everyDefinitionTypeSupportsApprovedUpdatesAndDeletesWithoutEarlyWrites() {
        var free=clientAdmin.create(new com.example.cacher.dto.ClientSystemDtos.Input("FREE","Before",null));
        var extra=clientAdmin.create(new com.example.cacher.dto.ClientSystemDtos.Input("EXTRA","Extra",null));
        var service=serviceAdmin.create(new com.example.cacher.dto.ExternalServiceDtos.Input("FREE_SERVICE","Before","http://localhost:9090",null));
        var pair=existingWizard();
        long c=pair.client().existing().id(), e=pair.externalService().existing().id();
        var usage=usageAdmin.create(new com.example.cacher.dto.ServiceUsageDtos.Input(extra.id(),e,90L,1,2,null));
        var req=requestPatternAdmin.create(new com.example.cacher.dto.RequestPatternDtos.Input(c,e,"first",null));
        var res=responsePatternAdmin.create(new com.example.cacher.dto.ResponsePatternDtos.Input(c,e,"result",java.util.List.of("OK"),null));
        Object[][] candidates={
            {com.example.cacher.agent.OperationType.CLIENT_DEFINITION,"client_system",free.id(),free.version(),new com.example.cacher.dto.ClientSystemDtos.Input("FREE","After",free.version())},
            {com.example.cacher.agent.OperationType.EXTERNAL_SERVICE_DEFINITION,"external_service",service.id(),service.version(),new com.example.cacher.dto.ExternalServiceDtos.Input("FREE_SERVICE","After","http://localhost:9091",service.version())},
            {com.example.cacher.agent.OperationType.STALENESS_DEFINITION,"service_usage",usage.id(),usage.version(),new com.example.cacher.dto.ServiceUsageDtos.Input(extra.id(),e,120L,3,4,usage.version())},
            {com.example.cacher.agent.OperationType.REQUEST_TEMPLATE,"request_key_pattern",req.id(),req.version(),new com.example.cacher.dto.RequestPatternDtos.Input(c,e,"second",req.version())},
            {com.example.cacher.agent.OperationType.RESPONSE_TEMPLATE,"response_key_pattern",res.id(),res.version(),new com.example.cacher.dto.ResponsePatternDtos.Input(c,e,"result",java.util.List.of("UPDATED"),res.version())}
        };
        for(var candidate:candidates) {
            var type=(com.example.cacher.agent.OperationType)candidate[0];String table=(String)candidate[1];long id=(Long)candidate[2],version=(Long)candidate[3];
            TestAgentAuthentication.all("maker");
            var pending=definitionChanges.submit(type,com.example.cacher.agent.DefinitionChangeService.Action.UPDATE,id,version,candidate[4],java.util.UUID.randomUUID());
            assertThat(jdbc.queryForObject("SELECT version FROM "+table+" WHERE id=?",Long.class,id)).isEqualTo(version);
            TestAgentAuthentication.all("checker");changeRequests.approve(pending.requestId(),0,null);
            long updated=jdbc.queryForObject("SELECT version FROM "+table+" WHERE id=?",Long.class,id);
            assertThat(updated).isGreaterThan(version);
            TestAgentAuthentication.all("maker");
            var removal=definitionChanges.submit(type,com.example.cacher.agent.DefinitionChangeService.Action.DELETE,id,updated,null,java.util.UUID.randomUUID());
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE id=?",Integer.class,id)).isEqualTo(1);
            TestAgentAuthentication.all("checker");changeRequests.reject(removal.requestId(),0,"Keep it");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE id=?",Integer.class,id)).isEqualTo(1);
            TestAgentAuthentication.all("maker");
            var retry=definitionChanges.submit(type,com.example.cacher.agent.DefinitionChangeService.Action.DELETE,id,updated,null,java.util.UUID.randomUUID());
            TestAgentAuthentication.all("checker");changeRequests.approve(retry.requestId(),0,null);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE id=?",Integer.class,id)).isZero();
            if(type==com.example.cacher.agent.OperationType.RESPONSE_TEMPLATE)
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM response_item_path_value WHERE response_key_pattern=?",Integer.class,id)).isZero();
        }
    }
    @Test void operationTypeFilteringAndSortingRespectOwnershipBeforePagination() {
        TestAgentAuthentication.all("maker");
        definitionChanges.submit(com.example.cacher.agent.OperationType.CLIENT_DEFINITION,com.example.cacher.agent.DefinitionChangeService.Action.CREATE,null,null,
            new com.example.cacher.dto.ClientSystemDtos.Input("TYPE_TEST","Type",null),java.util.UUID.randomUUID());
        var input=newWizard("result",java.util.List.of());
        definitionChanges.submit(com.example.cacher.agent.OperationType.CACHE_WIZARD,com.example.cacher.agent.DefinitionChangeService.Action.WIZARD,null,null,input,input.operationId());
        var filtered=changeRequests.list(com.example.cacher.agent.ChangeRequestService.View.MINE,null,0,25,null,null,null,
            com.example.cacher.agent.CacheChangeSearch.SortField.operationType,org.springframework.data.domain.Sort.Direction.ASC,null,null,com.example.cacher.agent.OperationType.CLIENT_DEFINITION);
        assertThat(filtered.totalElements()).isEqualTo(1);
        assertThat(filtered.items().getFirst().operationType()).isEqualTo(com.example.cacher.agent.OperationType.CLIENT_DEFINITION);
        var sorted=changeRequests.list(com.example.cacher.agent.ChangeRequestService.View.MINE,null,0,1,null,null,null,
            com.example.cacher.agent.CacheChangeSearch.SortField.operationType,org.springframework.data.domain.Sort.Direction.ASC,null,null,null);
        assertThat(sorted.totalElements()).isEqualTo(2);assertThat(sorted.items().getFirst().operationType()).isEqualTo(com.example.cacher.agent.OperationType.CLIENT_DEFINITION);
        var descending=changeRequests.list(com.example.cacher.agent.ChangeRequestService.View.MINE,null,0,1,null,null,null,
            com.example.cacher.agent.CacheChangeSearch.SortField.operationType,org.springframework.data.domain.Sort.Direction.DESC,null,null,null);
        assertThat(descending.items().getFirst().operationType()).isEqualTo(com.example.cacher.agent.OperationType.CACHE_WIZARD);
        TestAgentAuthentication.all("other");
        assertThat(changeRequests.list(com.example.cacher.agent.ChangeRequestService.View.MINE,null,0,25).totalElements()).isZero();
        assertThat(changeRequests.list(com.example.cacher.agent.ChangeRequestService.View.REVIEW,null,0,25).totalElements()).isEqualTo(2);
    }
    @Test void wizardUpdatesEverySelectedDefinitionAtomicallyAndReplaysWithoutSecondUpdate() {
        var input=existingWizard();
        var changes=new com.example.cacher.dto.CacheWizardDtos.Changes(
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>(null,input.client().existing(),new com.example.cacher.dto.ClientSystemDtos.Input("ERP","Updated ERP",null))),
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>(null,input.externalService().existing(),new com.example.cacher.dto.ExternalServiceDtos.Input("GIB","Updated GIB","http://localhost:9090/updated",null))),
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>(null,input.usage().existing(),new com.example.cacher.dto.CacheWizardDtos.Usage(120L,100,200))),
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>(null,input.requestPattern().existing(),new com.example.cacher.dto.CacheWizardDtos.RequestPattern("kimlikNo"))),
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>(null,input.responsePattern().existing(),new com.example.cacher.dto.CacheWizardDtos.ResponsePattern("result",java.util.List.of("OK","SUCCESS")))));
        var submission=wizardChanges(input,changes);
        var result=wizard.save(submission);
        assertThat(clientAdmin.list("ERP",0).content().getFirst().name()).isEqualTo("Updated ERP");
        assertThat(serviceAdmin.list("GIB",0).content().getFirst().url()).isEqualTo("http://localhost:9090/updated");
        assertThat(usageAdmin.list(result.clientId(),result.externalServiceId(),0).content().getFirst().cacheSeconds()).isEqualTo(120);
        assertThat(requestPatternAdmin.list(result.clientId(),result.externalServiceId(),0).content().getFirst().itemPath()).isEqualTo("kimlikNo");
        var response=responsePatternAdmin.list(result.clientId(),result.externalServiceId(),0).content().getFirst();
        assertThat(response.itemPathValues()).containsExactly("OK","SUCCESS");
        assertThat(response.version()).isGreaterThan(input.responsePattern().existing().version());
        assertThat(wizard.save(submission)).isEqualTo(result);
        assertThat(responsePatternAdmin.list(result.clientId(),result.externalServiceId(),0).content().getFirst()).isEqualTo(response);
        assertThat(count("client_system")).isEqualTo(2);
    }
    @Test void wizardAppliesMultipleRowAddsAndUpdatesInOneCommit() {
        var input=existingWizard();
        var unused=clientAdmin.create(new com.example.cacher.dto.ClientSystemDtos.Input("UNUSED","Unused",null));
        var unusedService=serviceAdmin.create(new com.example.cacher.dto.ExternalServiceDtos.Input("UNUSED","Unused","http://localhost:9090/unused",null));
        var changes=new com.example.cacher.dto.CacheWizardDtos.Changes(
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>(null,new com.example.cacher.dto.CacheWizardDtos.Reference(unused.id(),unused.version()),new com.example.cacher.dto.ClientSystemDtos.Input("UNUSED","Updated unused",null)),
                new com.example.cacher.dto.CacheWizardDtos.Change<>("new-client",null,new com.example.cacher.dto.ClientSystemDtos.Input("ADDED","Added",null))),
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>(null,new com.example.cacher.dto.CacheWizardDtos.Reference(unusedService.id(),unusedService.version()),new com.example.cacher.dto.ExternalServiceDtos.Input("UNUSED","Updated unused","http://localhost:9090/updated-unused",null))),null,
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>(null,input.requestPattern().existing(),new com.example.cacher.dto.CacheWizardDtos.RequestPattern("newId"))),
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>(null,input.responsePattern().existing(),new com.example.cacher.dto.CacheWizardDtos.ResponsePattern("result",java.util.List.of("UPDATED")))));
        wizard.save(wizardChanges(input,changes));
        assertThat(clientAdmin.list("UNUSED",0).content().getFirst().name()).isEqualTo("Updated unused");
        assertThat(serviceAdmin.list("UNUSED",0).content().getFirst().name()).isEqualTo("Updated unused");
        assertThat(clientAdmin.list("ADDED",0).content()).hasSize(1);
        assertThat(responsePatterns.findById(input.responsePattern().existing().id())).isPresent();
        assertThat(responseValues.findByResponseKeyPatternIdOrderByIdAsc(input.responsePattern().existing().id())).hasSize(1);
        assertThat(count("request_key_pattern")).isEqualTo(2);
        assertThat(count("response_key_pattern")).isEqualTo(2);
    }
    @Test void wizardResolvesSelectedDraftKeysForAllFiveSteps() {
        var changes=new com.example.cacher.dto.CacheWizardDtos.Changes(
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>("c",null,new com.example.cacher.dto.ClientSystemDtos.Input("NEWC","New client",null))),
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>("s",null,new com.example.cacher.dto.ExternalServiceDtos.Input("NEWS","New service","http://localhost:9090/new",null))),
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>("u",null,new com.example.cacher.dto.CacheWizardDtos.Usage(60L,null,null))),
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>("q",null,new com.example.cacher.dto.CacheWizardDtos.RequestPattern("id"))),
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>("r",null,new com.example.cacher.dto.CacheWizardDtos.ResponsePattern("result",java.util.List.of("OK")))));
        var input=new com.example.cacher.dto.CacheWizardDtos.Input(java.util.UUID.randomUUID(),
            new com.example.cacher.dto.CacheWizardDtos.Selection<>(null,null,"c"),new com.example.cacher.dto.CacheWizardDtos.Selection<>(null,null,"s"),
            new com.example.cacher.dto.CacheWizardDtos.Selection<>(null,null,"u"),new com.example.cacher.dto.CacheWizardDtos.Selection<>(null,null,"q"),
            new com.example.cacher.dto.CacheWizardDtos.Selection<>(null,null,"r"),changes);
        var result=wizard.save(input);
        assertThat(usageAdmin.list(result.clientId(),result.externalServiceId(),0).content().getFirst().id()).isEqualTo(result.serviceUsageId());
        assertThat(requestPatternAdmin.list(result.clientId(),result.externalServiceId(),0).content().getFirst().id()).isEqualTo(result.requestPatternId());
        assertThat(responsePatternAdmin.list(result.clientId(),result.externalServiceId(),0).content().getFirst().id()).isEqualTo(result.responsePatternId());
    }
    @Test void wizardRollsBackEarlierUpdatesAndAddsWhenFinalMutationIsStale() {
        var input=existingWizard();
        var changes=new com.example.cacher.dto.CacheWizardDtos.Changes(
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>("new-client",null,new com.example.cacher.dto.ClientSystemDtos.Input("ADDED","Should roll back",null)),
                new com.example.cacher.dto.CacheWizardDtos.Change<>(null,input.client().existing(),new com.example.cacher.dto.ClientSystemDtos.Input("ERP","Should roll back",null))),null,null,null,
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>(null,input.responsePattern().existing(),new com.example.cacher.dto.CacheWizardDtos.ResponsePattern("result",java.util.List.of("NEW")))));
        jdbc.update("UPDATE response_key_pattern SET version=version+1 WHERE id=?",input.responsePattern().existing().id());
        assertThatThrownBy(()->wizard.save(wizardChanges(input,changes))).isInstanceOf(ProxyException.class);
        assertThat(clientAdmin.list("ADDED",0).content()).isEmpty();
        assertThat(clientAdmin.list("ERP",0).content().getFirst().name()).isEqualTo("ERP");
        assertThat(count("cache_wizard_operation")).isZero();
    }
    @Test void wizardRejectsNullValueMutationsForEveryDefinitionTypeBeforeWriting() {
        var input=existingWizard();
        var deletions=java.util.List.of(
            new com.example.cacher.dto.CacheWizardDtos.Changes(java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>(null,input.client().existing(),null)),null,null,null,null),
            new com.example.cacher.dto.CacheWizardDtos.Changes(null,java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>(null,input.externalService().existing(),null)),null,null,null),
            new com.example.cacher.dto.CacheWizardDtos.Changes(null,null,java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>(null,input.usage().existing(),null)),null,null),
            new com.example.cacher.dto.CacheWizardDtos.Changes(null,null,null,java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>(null,input.requestPattern().existing(),null)),null),
            new com.example.cacher.dto.CacheWizardDtos.Changes(null,null,null,null,java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>(null,input.responsePattern().existing(),null))));
        for(var changes:deletions) {
            assertThatThrownBy(()->wizard.save(wizardChanges(input,changes))).isInstanceOfSatisfying(ProxyException.class, error->{
                assertThat(error.getStatus()).isEqualTo(org.springframework.http.HttpStatus.BAD_REQUEST);
                assertThat(error.getCode()).isEqualTo("INVALID_WIZARD");
            });
        }
        assertThat(count("client_system")).isEqualTo(2);
        assertThat(count("external_service")).isEqualTo(1);
        assertThat(count("service_usage")).isEqualTo(2);
        assertThat(count("request_key_pattern")).isEqualTo(2);
        assertThat(count("response_key_pattern")).isEqualTo(2);
        assertThat(count("cache_wizard_operation")).isZero();
    }
    private com.example.cacher.dto.CacheWizardDtos.Input wizardPatternReplacement(com.example.cacher.dto.CacheWizardDtos.Input input,
            String responsePath,java.util.List<String> values,java.util.List<com.example.cacher.dto.CacheWizardDtos.Reference> requestDeletes,
            java.util.List<com.example.cacher.dto.CacheWizardDtos.Reference> responseDeletes) {
        return new com.example.cacher.dto.CacheWizardDtos.Input(input.operationId(),input.client(),input.externalService(),input.usage(),
            newChoice(new com.example.cacher.dto.CacheWizardDtos.RequestPattern("vkn")),
            newChoice(new com.example.cacher.dto.CacheWizardDtos.ResponsePattern(responsePath,values)),
            new com.example.cacher.dto.CacheWizardDtos.Changes(null,null,null,null,null,requestDeletes,responseDeletes));
    }
    @Test void wizardRejectsAnAdditionalPatternWhetherInlineOrStaged() {
        var input=existingWizard();
        var requestCreate=new com.example.cacher.dto.CacheWizardDtos.Input(java.util.UUID.randomUUID(),input.client(),input.externalService(),input.usage(),
            newChoice(new com.example.cacher.dto.CacheWizardDtos.RequestPattern("extra")),input.responsePattern());
        var responseCreate=new com.example.cacher.dto.CacheWizardDtos.Input(java.util.UUID.randomUUID(),input.client(),input.externalService(),input.usage(),input.requestPattern(),
            newChoice(new com.example.cacher.dto.CacheWizardDtos.ResponsePattern("extra",java.util.List.of("OK"))));
        var requestChanges=new com.example.cacher.dto.CacheWizardDtos.Changes(null,null,null,
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>("extra",null,new com.example.cacher.dto.CacheWizardDtos.RequestPattern("extra"))),null);
        var responseChanges=new com.example.cacher.dto.CacheWizardDtos.Changes(null,null,null,null,
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>("extra",null,new com.example.cacher.dto.CacheWizardDtos.ResponsePattern("extra",java.util.List.of("OK")))));
        for(var submission:java.util.List.of(requestCreate,responseCreate,wizardChanges(input,requestChanges),wizardChanges(input,responseChanges))) {
            assertThatThrownBy(()->wizard.save(submission)).isInstanceOfSatisfying(ProxyException.class,error->{
                assertThat(error.getStatus()).isEqualTo(org.springframework.http.HttpStatus.CONFLICT);
                assertThat(error.getCode()).isEqualTo("WIZARD_PATTERN_LIMIT");
            });
        }
        assertThat(count("request_key_pattern")).isEqualTo(2);
        assertThat(count("response_key_pattern")).isEqualTo(2);
        assertThat(count("cache_wizard_operation")).isZero();
    }
    @Test void wizardCannotReplaceOnePatternWithTwoAndRollsBackEarlierUpdates() {
        var input=existingWizard();
        var clientUpdate=java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>(null,input.client().existing(),new com.example.cacher.dto.ClientSystemDtos.Input("ERP","Must roll back",null)));
        var requestChanges=new com.example.cacher.dto.CacheWizardDtos.Changes(clientUpdate,null,null,
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>("first",null,new com.example.cacher.dto.CacheWizardDtos.RequestPattern("first")),
                new com.example.cacher.dto.CacheWizardDtos.Change<>("second",null,new com.example.cacher.dto.CacheWizardDtos.RequestPattern("second"))),null,
            java.util.List.of(input.requestPattern().existing()),null);
        var first=new com.example.cacher.dto.CacheWizardDtos.Input(input.operationId(),input.client(),input.externalService(),input.usage(),
            new com.example.cacher.dto.CacheWizardDtos.Selection<>(null,null,"first"),input.responsePattern(),requestChanges);
        var responseChanges=new com.example.cacher.dto.CacheWizardDtos.Changes(clientUpdate,null,null,null,
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>("first",null,new com.example.cacher.dto.CacheWizardDtos.ResponsePattern("first",java.util.List.of("OK"))),
                new com.example.cacher.dto.CacheWizardDtos.Change<>("second",null,new com.example.cacher.dto.CacheWizardDtos.ResponsePattern("second",java.util.List.of("OK")))),
            null,java.util.List.of(input.responsePattern().existing()));
        var second=new com.example.cacher.dto.CacheWizardDtos.Input(input.operationId(),input.client(),input.externalService(),input.usage(),input.requestPattern(),
            new com.example.cacher.dto.CacheWizardDtos.Selection<>(null,null,"first"),responseChanges);
        for(var submission:java.util.List.of(first,second))
            assertThatThrownBy(()->wizard.save(submission)).isInstanceOf(ProxyException.class).hasMessageContaining("yalnızca bir şablon");
        assertThat(clientAdmin.list("ERP",0).content().getFirst().name()).isEqualTo("ERP");
        assertThat(requestPatterns.findById(input.requestPattern().existing().id())).isPresent();
        assertThat(responsePatterns.findById(input.responsePattern().existing().id())).isPresent();
        assertThat(count("cache_wizard_operation")).isZero();
    }
    @Test void wizardRechecksAnEmptyListBeforeCreatingAndRejectsASecondPreparedRequest() {
        for(boolean request:java.util.List.of(true,false)) {
            var input=existingWizard();
            if(request) requestPatternAdmin.delete(input.requestPattern().existing().id(),input.requestPattern().existing().version());
            else responsePatternAdmin.delete(input.responsePattern().existing().id(),input.responsePattern().existing().version());
            var first=new com.example.cacher.dto.CacheWizardDtos.Input(java.util.UUID.randomUUID(),input.client(),input.externalService(),input.usage(),
                request ? newChoice(new com.example.cacher.dto.CacheWizardDtos.RequestPattern("new")) : input.requestPattern(),
                request ? input.responsePattern() : newChoice(new com.example.cacher.dto.CacheWizardDtos.ResponsePattern("new",java.util.List.of("OK"))));
            var second=new com.example.cacher.dto.CacheWizardDtos.Input(java.util.UUID.randomUUID(),first.client(),first.externalService(),first.usage(),first.requestPattern(),first.responsePattern());
            wizard.save(first);
            assertThatThrownBy(()->wizard.save(second)).isInstanceOf(ProxyException.class).hasMessageContaining("yalnızca bir şablon");
        }
        assertThat(count("request_key_pattern")).isEqualTo(2);
        assertThat(count("response_key_pattern")).isEqualTo(2);
        assertThat(count("cache_wizard_operation")).isEqualTo(2);
    }
    @Test void wizardRequiresLegacyMultiplePatternsToBeReducedToOne() {
        var input=existingWizard();
        var extra=requestPatternAdmin.create(new com.example.cacher.dto.RequestPatternDtos.Input(input.client().existing().id(),input.externalService().existing().id(),"extra",null));
        assertThatThrownBy(()->wizard.save(input)).isInstanceOf(ProxyException.class).hasMessageContaining("yalnızca bir şablon");
        var changes=new com.example.cacher.dto.CacheWizardDtos.Changes(null,null,null,null,null,
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Reference(extra.id(),extra.version())),null);
        wizard.save(wizardChanges(input,changes));
        assertThat(requestPatterns.findById(input.requestPattern().existing().id())).isPresent();
        assertThat(requestPatterns.findById(extra.id())).isEmpty();
    }
    @Test void wizardAtomicallyReplacesBothPatternsAndTheirValuesAndReplaysWithoutDeletingAgain() {
        var input=existingWizard();
        var submission=wizardPatternReplacement(input,"result",java.util.List.of("NEW"),
            java.util.List.of(input.requestPattern().existing()),java.util.List.of(input.responsePattern().existing()));
        var result=wizard.save(submission);
        assertThat(requestPatterns.findById(input.requestPattern().existing().id())).isEmpty();
        assertThat(responsePatterns.findById(input.responsePattern().existing().id())).isEmpty();
        assertThat(responseValues.findByResponseKeyPatternIdOrderByIdAsc(input.responsePattern().existing().id())).isEmpty();
        assertThat(result.requestPatternId()).isNotEqualTo(input.requestPattern().existing().id());
        assertThat(result.responsePatternId()).isNotEqualTo(input.responsePattern().existing().id());
        assertThat(responsePatternAdmin.list(result.clientId(),result.externalServiceId(),0).content().getFirst().itemPathValues()).containsExactly("NEW");
        assertThat(count("request_key_pattern")).isEqualTo(2);
        assertThat(count("response_key_pattern")).isEqualTo(2);
        assertThat(wizard.save(submission)).isEqualTo(result);
        assertThat(count("cache_wizard_operation")).isEqualTo(1);
    }
    @Test void wizardRollsBackPatternDeletionsAndReplacementWhenResponseCreationFails() {
        var input=existingWizard();
        var original=responseValues.findByResponseKeyPatternIdOrderByIdAsc(input.responsePattern().existing().id()).size();
        var submission=wizardPatternReplacement(input,"result + status",java.util.List.of("ONE"),
            java.util.List.of(input.requestPattern().existing()),java.util.List.of(input.responsePattern().existing()));
        assertThatThrownBy(()->wizard.save(submission)).isInstanceOf(ProxyException.class).hasMessageContaining("değer sayısı");
        assertThat(requestPatterns.findById(input.requestPattern().existing().id())).isPresent();
        assertThat(responsePatterns.findById(input.responsePattern().existing().id())).isPresent();
        assertThat(responseValues.findByResponseKeyPatternIdOrderByIdAsc(input.responsePattern().existing().id())).hasSize(original);
        assertThat(count("request_key_pattern")).isEqualTo(2);
        assertThat(count("response_key_pattern")).isEqualTo(2);
        assertThat(count("cache_wizard_operation")).isZero();
    }
    @Test void wizardRejectsStalePatternDeletionAndRollsBackEarlierRemoval() {
        var input=existingWizard();
        jdbc.update("UPDATE response_key_pattern SET version=version+1 WHERE id=?",input.responsePattern().existing().id());
        var submission=wizardPatternReplacement(input,"result",java.util.List.of("NEW"),
            java.util.List.of(input.requestPattern().existing()),java.util.List.of(input.responsePattern().existing()));
        assertThatThrownBy(()->wizard.save(submission)).isInstanceOf(ProxyException.class);
        assertThat(requestPatterns.findById(input.requestPattern().existing().id())).isPresent();
        assertThat(responsePatterns.findById(input.responsePattern().existing().id())).isPresent();
        assertThat(count("cache_wizard_operation")).isZero();
    }
    @Test void wizardRejectsSelectedDuplicateOrUpdatedPatternDeletions() {
        var input=existingWizard();
        var ref=input.requestPattern().existing();
        var deletion=new com.example.cacher.dto.CacheWizardDtos.Changes(null,null,null,null,null,java.util.List.of(ref),null);
        assertThatThrownBy(()->wizard.save(wizardChanges(input,deletion))).isInstanceOf(ProxyException.class).hasMessageContaining("Kaldırılacak şablon seçili olamaz");
        var duplicate=wizardPatternReplacement(input,"result",java.util.List.of("NEW"),java.util.List.of(ref,ref),java.util.List.of());
        assertThatThrownBy(()->wizard.save(duplicate)).isInstanceOf(ProxyException.class).hasMessageContaining("birden fazla işlem");
        var updateAndDelete=new com.example.cacher.dto.CacheWizardDtos.Changes(null,null,null,
            java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>(null,ref,new com.example.cacher.dto.CacheWizardDtos.RequestPattern("id"))),null,
            java.util.List.of(ref),null);
        assertThatThrownBy(()->wizard.save(wizardChanges(input,updateAndDelete))).isInstanceOf(ProxyException.class).hasMessageContaining("birden fazla işlem");
        assertThat(requestPatterns.findById(ref.id())).isPresent();
        assertThat(count("cache_wizard_operation")).isZero();
    }
    @Test void wizardCannotDeletePatternsFromAnotherClientServicePair() {
        var input=existingWizard();
        var other=clientAdmin.list("CRM",0).content().getFirst();
        var request=requestPatternAdmin.list(other.id(),input.externalService().existing().id(),0).content().getFirst();
        var response=responsePatternAdmin.list(other.id(),input.externalService().existing().id(),0).content().getFirst();
        var requestRef=new com.example.cacher.dto.CacheWizardDtos.Reference(request.id(),request.version());
        var responseRef=new com.example.cacher.dto.CacheWizardDtos.Reference(response.id(),response.version());
        assertThatThrownBy(()->wizard.save(wizardPatternReplacement(input,"result",java.util.List.of("NEW"),java.util.List.of(requestRef),java.util.List.of())))
            .isInstanceOf(ProxyException.class).hasMessageContaining("aynı Client");
        assertThatThrownBy(()->wizard.save(wizardPatternReplacement(input,"result",java.util.List.of("NEW"),java.util.List.of(),java.util.List.of(responseRef))))
            .isInstanceOf(ProxyException.class).hasMessageContaining("aynı Client");
        assertThat(requestPatterns.findById(request.id())).isPresent();
        assertThat(responsePatterns.findById(response.id())).isPresent();
        assertThat(count("cache_wizard_operation")).isZero();
    }
    @Test void wizardDoesNotMoveOtherPairPatterns() {
        var input=existingWizard();
        var other=clientAdmin.list("CRM",0).content().getFirst();
        var otherPattern=requestPatternAdmin.list(other.id(),input.externalService().existing().id(),0).content().getFirst();
        var wrongPair=new com.example.cacher.dto.CacheWizardDtos.Changes(null,null,null,java.util.List.of(new com.example.cacher.dto.CacheWizardDtos.Change<>(null,
            new com.example.cacher.dto.CacheWizardDtos.Reference(otherPattern.id(),otherPattern.version()),new com.example.cacher.dto.CacheWizardDtos.RequestPattern("changed"))),null);
        assertThatThrownBy(()->wizard.save(wizardChanges(input,wrongPair))).isInstanceOf(ProxyException.class).hasMessageContaining("aynı Client");
        assertThat(requestPatternAdmin.list(other.id(),input.externalService().existing().id(),0).content().getFirst()).isEqualTo(otherPattern);
        assertThat(count("cache_wizard_operation")).isZero();
    }
    @Test void wizardRejectsDuplicateMutationsAndUnknownDraftSelection() {
        var input=existingWizard();
        var update=new com.example.cacher.dto.CacheWizardDtos.Change<>(null,input.client().existing(),new com.example.cacher.dto.ClientSystemDtos.Input("ERP","Edited",null));
        var changes=new com.example.cacher.dto.CacheWizardDtos.Changes(java.util.List.of(update,update),null,null,null,null);
        assertThatThrownBy(()->wizard.save(wizardChanges(input,changes))).isInstanceOf(ProxyException.class).hasMessageContaining("birden fazla işlem");
        var unknown=new com.example.cacher.dto.CacheWizardDtos.Input(java.util.UUID.randomUUID(),input.client(),input.externalService(),input.usage(),
            new com.example.cacher.dto.CacheWizardDtos.Selection<>(null,null,"missing"),input.responsePattern(),null);
        assertThatThrownBy(()->wizard.save(unknown)).isInstanceOf(ProxyException.class).hasMessageContaining("taslak değişikliklerde bulunamadı");
        assertThat(count("cache_wizard_operation")).isZero();
    }
    @Test void wizardCreatesWholeGraphAndReplaysReceiptWithoutDuplicatingDefinitions() {
        var input=newWizard("result + active",java.util.List.of("OK|true","SUCCESS|true"));
        var result=wizard.save(input);
        assertThat(count("client_system")).isEqualTo(3);
        assertThat(count("external_service")).isEqualTo(2);
        assertThat(count("service_usage")).isEqualTo(3);
        assertThat(count("request_key_pattern")).isEqualTo(3);
        assertThat(count("response_key_pattern")).isEqualTo(3);
        var usage=usageAdmin.list(result.clientId(),result.externalServiceId(),0).content().getFirst();
        assertThat(usage.id()).isEqualTo(result.serviceUsageId());
        assertThat(usage.cacheSeconds()).isEqualTo(86400);
        var response=responsePatternAdmin.list(result.clientId(),result.externalServiceId(),0).content().getFirst();
        assertThat(response.id()).isEqualTo(result.responsePatternId());
        assertThat(response.itemPathValues()).containsExactly("OK|true","SUCCESS|true");
        assertThat(wizard.save(input)).isEqualTo(result);
        assertThat(wizard.result(input.operationId())).isEqualTo(result);
        assertThat(count("cache_wizard_operation")).isEqualTo(1);
        assertThat(count("request_key_pattern")).isEqualTo(3);
        assertThat(calls).hasValue(0);
    }
    @Test void wizardRollsBackAllDefinitionsAndReceiptIfFinalResponseValidationFails() {
        var input=newWizard("result + active",java.util.List.of("ONLY_ONE_VALUE"));
        assertThatThrownBy(()->wizard.save(input)).isInstanceOf(ProxyException.class).hasMessageContaining("değer sayısı");
        assertThat(count("client_system")).isEqualTo(2);
        assertThat(count("external_service")).isEqualTo(1);
        assertThat(count("service_usage")).isEqualTo(2);
        assertThat(count("cache_definition")).isEqualTo(2);
        assertThat(count("request_key_pattern")).isEqualTo(2);
        assertThat(count("response_key_pattern")).isEqualTo(2);
        assertThat(count("cache_wizard_operation")).isZero();
    }
    @Test void wizardReusesExistingRowsWithoutChangingVersionsAndSupportsMixedDefinitions() {
        var input=existingWizard();
        var before=usageAdmin.list(null,null,0);
        var result=wizard.save(input);
        assertThat(result.serviceUsageId()).isEqualTo(input.usage().existing().id());
        assertThat(count("client_system")).isEqualTo(2);
        assertThat(count("request_key_pattern")).isEqualTo(2);
        assertThat(usageAdmin.list(null,null,0)).isEqualTo(before);
        var mixed=new com.example.cacher.dto.CacheWizardDtos.Input(java.util.UUID.randomUUID(),input.client(),input.externalService(),input.usage(),input.requestPattern(),
            newChoice(new com.example.cacher.dto.CacheWizardDtos.ResponsePattern("result",java.util.List.of("OK"))),
            new com.example.cacher.dto.CacheWizardDtos.Changes(null,null,null,null,null,null,java.util.List.of(input.responsePattern().existing())));
        var mixedResult=wizard.save(mixed);
        assertThat(mixedResult.serviceUsageId()).isEqualTo(result.serviceUsageId());
        assertThat(count("cache_definition")).isEqualTo(2);
        assertThat(count("request_key_pattern")).isEqualTo(2);
        assertThat(count("response_key_pattern")).isEqualTo(2);
    }
    @Test void wizardRejectsStaleSelectionsAndWrongRelationsWithoutPartialWrites() {
        var input=existingWizard();
        var q=input.requestPattern().existing();
        jdbc.update("UPDATE request_key_pattern SET version=version+1 WHERE id=?",q.id());
        assertThatThrownBy(()->wizard.save(input)).isInstanceOf(ProxyException.class).hasMessageContaining("İstek Şablonu tanımı değişti");
        var fresh=existingWizard();
        var other=responsePatternAdmin.list(null,null,0).content().stream().filter(r->r.client().id()!=fresh.client().existing().id()).findFirst().orElseThrow();
        var mismatched=new com.example.cacher.dto.CacheWizardDtos.Input(java.util.UUID.randomUUID(),fresh.client(),fresh.externalService(),fresh.usage(),
            fresh.requestPattern(),existingChoice(other.id(),other.version()));
        assertThatThrownBy(()->wizard.save(mismatched)).isInstanceOf(ProxyException.class).hasMessageContaining("aynı Client");
        assertThat(count("request_key_pattern")).isEqualTo(2);
        assertThat(count("cache_wizard_operation")).isZero();
    }
    @Test void wizardDetectsResponseValueOnlyChangesAndDuplicateUsage() {
        var input=existingWizard();
        var r=input.responsePattern().existing();
        responsePatternAdmin.update(r.id(),new com.example.cacher.dto.ResponsePatternDtos.Input(input.client().existing().id(),input.externalService().existing().id(),"result",java.util.List.of("NEW"),r.version()));
        assertThatThrownBy(()->wizard.save(input)).isInstanceOf(ProxyException.class).hasMessageContaining("Yanıt Şablonu tanımı değişti");
        var fresh=existingWizard();
        var duplicate=new com.example.cacher.dto.CacheWizardDtos.Input(java.util.UUID.randomUUID(),fresh.client(),fresh.externalService(),
            newChoice(new com.example.cacher.dto.CacheWizardDtos.Usage(60L,null,null)),fresh.requestPattern(),fresh.responsePattern());
        assertThatThrownBy(()->wizard.save(duplicate)).isInstanceOf(ProxyException.class).hasMessageContaining("zaten bir bayatlama");
        assertThat(count("service_usage")).isEqualTo(2);
        assertThat(count("cache_wizard_operation")).isZero();
    }
    @Test void wizardRequiresUpdateAndProtectsReceiptsByOwnerAndRequest() {
        var input=newWizard("result",java.util.List.of("OK"));
        TestAgentAuthentication.permissions("reader",CACHE_READ);
        assertThatThrownBy(()->wizard.save(input)).isInstanceOf(AccessDeniedException.class);
        assertThat(count("cache_wizard_operation")).isZero();
        TestAgentAuthentication.all("editor");
        wizard.save(input);
        var changed=new com.example.cacher.dto.CacheWizardDtos.Input(input.operationId(),input.client(),input.externalService(),input.usage(),input.requestPattern(),
            newChoice(new com.example.cacher.dto.CacheWizardDtos.ResponsePattern("result",java.util.List.of("DIFFERENT"))));
        assertThatThrownBy(()->wizard.save(changed)).isInstanceOf(ProxyException.class).hasMessageContaining("farklı bir tanım");
        TestAgentAuthentication.all("other");
        assertThatThrownBy(()->wizard.result(input.operationId())).isInstanceOf(ProxyException.class).hasMessageContaining("bulunamadı");
        assertThatThrownBy(()->wizard.save(input)).isInstanceOf(ProxyException.class).hasMessageContaining("bulunamadı");
    }
    @Test void responsePatternAdministrationListsFiltersAndSavesMultipleValues() {
        var rows=responsePatternAdmin.list(null,null,0).content();
        assertThat(rows).hasSize(2);
        var base=rows.getFirst();
        assertThat(responsePatternAdmin.list(base.client().id(),base.externalService().id(),0).content()).hasSize(1);
        assertThat(responsePatternAdmin.list(base.client().id(),999999L,0).content()).isEmpty();
        var input=new com.example.cacher.dto.ResponsePatternDtos.Input(base.client().id(),base.externalService().id(),"islemSonucu + durum",java.util.List.of("OK|AKTIF","SUCCESS|AKTIF"),null);
        var created=responsePatternAdmin.create(input);
        assertThat(created.itemPathValues()).containsExactly("OK|AKTIF","SUCCESS|AKTIF");
        assertThat(responsePatternAdmin.list(base.client().id(),base.externalService().id(),0).content().getFirst().itemPathValues()).isEqualTo(created.itemPathValues());
        jdbc.update("UPDATE response_key_pattern SET pattern_order=0, check_item_path_value=7 WHERE id=?",created.id());
        // Only changing child values must still advance the parent optimistic-lock version.
        var updated=responsePatternAdmin.update(created.id(),new com.example.cacher.dto.ResponsePatternDtos.Input(base.client().id(),base.externalService().id(),created.itemPath(),java.util.List.of("NEW|AKTIF"),created.version()));
        assertThat(updated.version()).isGreaterThan(created.version());
        assertThat(jdbc.queryForObject("SELECT version FROM response_key_pattern WHERE id=?",Long.class,created.id())).isEqualTo(updated.version());
        assertThat(jdbc.queryForObject("SELECT pattern_order FROM response_key_pattern WHERE id=?",Integer.class,created.id())).isZero();
        assertThat(jdbc.queryForObject("SELECT check_item_path_value FROM response_key_pattern WHERE id=?",Integer.class,created.id())).isEqualTo(7);
        assertThat(responseValues.findByResponseKeyPatternIdOrderByIdAsc(created.id())).extracting(ResponseItemPathValue::getItemPathValue).containsExactly("NEW|AKTIF");
        assertThatThrownBy(()->responsePatternAdmin.update(created.id(),new com.example.cacher.dto.ResponsePatternDtos.Input(base.client().id(),base.externalService().id(),created.itemPath(),java.util.List.of("OLD|AKTIF"),created.version())))
                .isInstanceOfSatisfying(ProxyException.class,e->assertThat(e.getCode()).isEqualTo("RESPONSE_PATTERN_CHANGED"));
        assertThatThrownBy(()->responsePatternAdmin.delete(created.id(),created.version())).isInstanceOf(ProxyException.class);
        responsePatternAdmin.delete(created.id(),updated.version());
        assertThat(responseValues.findByResponseKeyPatternIdOrderByIdAsc(created.id())).isEmpty();
        assertThat(count("response_key_pattern")).isEqualTo(2);
        assertThat(count("request_key_pattern")).isEqualTo(2);
        assertThat(count("cache_definition")).isEqualTo(2);
    }
    @Test void responsePatternAdministrationValidatesTupleArityAndKeepsExactValues() {
        var base=responsePatternAdmin.list(null,null,0).content().getFirst();
        var created=responsePatternAdmin.create(new com.example.cacher.dto.ResponsePatternDtos.Input(base.client().id(),base.externalService().id(),"result",java.util.List.of(" OK ",""),null));
        assertThat(responseValues.findByResponseKeyPatternIdOrderByIdAsc(created.id())).extracting(ResponseItemPathValue::getItemPathValue).containsExactly(" OK ","");
        assertThatThrownBy(()->responsePatternAdmin.update(created.id(),new com.example.cacher.dto.ResponsePatternDtos.Input(base.client().id(),base.externalService().id(),"result + status",java.util.List.of("OK"),created.version())))
                .isInstanceOfSatisfying(ProxyException.class,e->assertThat(e.getStatus()).isEqualTo(org.springframework.http.HttpStatus.BAD_REQUEST));
        assertThat(responseValues.findByResponseKeyPatternIdOrderByIdAsc(created.id())).hasSize(2);
        var cleared=responsePatternAdmin.update(created.id(),new com.example.cacher.dto.ResponsePatternDtos.Input(base.client().id(),base.externalService().id(),"result",java.util.List.of(),created.version()));
        assertThat(cleared.itemPathValues()).isEmpty();
        assertThat(responseValues.findByResponseKeyPatternIdOrderByIdAsc(created.id())).isEmpty();
        assertThatThrownBy(()->responsePatternAdmin.create(new com.example.cacher.dto.ResponsePatternDtos.Input(base.client().id(),base.externalService().id(),"result +",java.util.List.of(),null))).isInstanceOf(ProxyException.class);
        assertThatThrownBy(()->responsePatternAdmin.create(new com.example.cacher.dto.ResponsePatternDtos.Input(999999L,base.externalService().id(),"result",java.util.List.of(),null)))
                .isInstanceOfSatisfying(ProxyException.class,e->assertThat(e.getCode()).isEqualTo("USAGE_REQUIRED"));
    }
    @Test void responsePatternAdministrationMovesRulesAndCreatesMissingDefinitions() {
        var base=responsePatternAdmin.list(null,null,0).content().getFirst();
        var client=clientAdmin.create(new com.example.cacher.dto.ClientSystemDtos.Input("RESPONSE_NEW","Response Client",null));
        usageAdmin.create(new com.example.cacher.dto.ServiceUsageDtos.Input(client.id(),base.externalService().id(),60L,null,null,null));
        var moved=responsePatternAdmin.update(base.id(),new com.example.cacher.dto.ResponsePatternDtos.Input(client.id(),base.externalService().id(),"result",java.util.List.of("OK"),base.version()));
        assertThat(moved.client().id()).isEqualTo(client.id());
        assertThat(count("cache_definition")).isEqualTo(3);
        for(int i=0;i<25;i++) responsePatternAdmin.create(new com.example.cacher.dto.ResponsePatternDtos.Input(client.id(),base.externalService().id(),"result",java.util.List.of("OK","SUCCESS"),null));
        assertThat(responsePatternAdmin.list(client.id(),null,0).content()).hasSize(25);
        assertThat(responsePatternAdmin.list(client.id(),null,1).content()).hasSize(1);
        assertThat(count("cache_definition")).isEqualTo(3);
    }
    @Test void responsePatternAdministrationEnforcesPermissions() {
        var row=responsePatternAdmin.list(null,null,0).content().getFirst();
        var input=new com.example.cacher.dto.ResponsePatternDtos.Input(row.client().id(),row.externalService().id(),"result",java.util.List.of("OK"),row.version());
        TestAgentAuthentication.permissions("reader",CACHE_READ);
        assertThat(responsePatternAdmin.list(null,null,0).content()).hasSize(2);
        assertThatThrownBy(()->responsePatternAdmin.create(input)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(()->responsePatternAdmin.update(row.id(),input)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(()->responsePatternAdmin.delete(row.id(),row.version())).isInstanceOf(AccessDeniedException.class);
        TestAgentAuthentication.permissions("none");
        assertThatThrownBy(()->responsePatternAdmin.list(null,null,0)).isInstanceOf(AccessDeniedException.class);
    }
    @Test void requestPatternAdministrationFiltersUpdatesMovesAndDeletesOnlyThePattern() {
        var rows=requestPatternAdmin.list(null,null,0).content();
        assertThat(rows).hasSize(2);
        var row=rows.getFirst(); var other=rows.getLast();
        assertThat(requestPatternAdmin.list(row.client().id(),row.externalService().id(),0).content()).hasSize(1);
        assertThat(requestPatternAdmin.list(row.client().id(),999999L,0).content()).isEmpty();
        jdbc.update("UPDATE request_key_pattern SET pattern_order=0, request_key_pattern_item_type=3, request_key_pattern_region=4, xml_namespace=N'keep' WHERE id=?",row.id());
        long definition=jdbc.queryForObject("SELECT cache_definition_id FROM request_key_pattern WHERE id=?",Long.class,row.id());
        var edited=requestPatternAdmin.update(row.id(),new com.example.cacher.dto.RequestPatternDtos.Input(row.client().id(),row.externalService().id(),"kimlikTipi + kimlikNo",row.version()));
        assertThat(edited.itemPath()).isEqualTo("kimlikTipi + kimlikNo");
        assertThat(jdbc.queryForObject("SELECT cache_definition_id FROM request_key_pattern WHERE id=?",Long.class,row.id())).isEqualTo(definition);
        assertThat(jdbc.queryForObject("SELECT pattern_order FROM request_key_pattern WHERE id=?",Integer.class,row.id())).isZero();
        assertThat(jdbc.queryForObject("SELECT xml_namespace FROM request_key_pattern WHERE id=?",String.class,row.id())).isEqualTo("keep");
        assertThat(jdbc.queryForObject("SELECT request_key_pattern_item_type FROM request_key_pattern WHERE id=?",Integer.class,row.id())).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT request_key_pattern_region FROM request_key_pattern WHERE id=?",Integer.class,row.id())).isEqualTo(4);
        assertThatThrownBy(()->requestPatternAdmin.delete(row.id(),row.version())).isInstanceOfSatisfying(ProxyException.class,e->assertThat(e.getCode()).isEqualTo("REQUEST_PATTERN_CHANGED"));
        assertThatThrownBy(()->requestPatternAdmin.update(row.id(),new com.example.cacher.dto.RequestPatternDtos.Input(row.client().id(),row.externalService().id(),"vkn",row.version())))
                .isInstanceOfSatisfying(ProxyException.class,e->assertThat(e.getCode()).isEqualTo("REQUEST_PATTERN_CHANGED"));
        var moved=requestPatternAdmin.update(row.id(),new com.example.cacher.dto.RequestPatternDtos.Input(other.client().id(),other.externalService().id(),"vkn",edited.version()));
        assertThat(moved.client().id()).isEqualTo(other.client().id());
        requestPatternAdmin.delete(moved.id(),moved.version());
        assertThat(count("request_key_pattern")).isEqualTo(1);
        assertThat(count("response_key_pattern")).isEqualTo(2);
        assertThat(count("cache_definition")).isEqualTo(2);
    }
    @Test void requestPatternAdministrationCreatesDefinitionOnlyWhenMissingAndUsesExistingDefinitions() {
        var row=requestPatternAdmin.list(null,null,0).content().getFirst();
        var input=new com.example.cacher.dto.RequestPatternDtos.Input(row.client().id(),row.externalService().id()," kimlikTipi + kimlikNo ",null);
        var added=requestPatternAdmin.create(input);
        assertThat(added.itemPath()).isEqualTo("kimlikTipi + kimlikNo");
        assertThat(count("cache_definition")).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT pattern_order FROM request_key_pattern WHERE id=?",Integer.class,added.id())).isEqualTo(1);
        var client=clientAdmin.create(new com.example.cacher.dto.ClientSystemDtos.Input("NEW","New",null));
        var usage=usageAdmin.create(new com.example.cacher.dto.ServiceUsageDtos.Input(client.id(),row.externalService().id(),60L,null,null,null));
        requestPatternAdmin.create(new com.example.cacher.dto.RequestPatternDtos.Input(client.id(),row.externalService().id(),"vkn",null));
        assertThat(count("cache_definition")).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cache_definition WHERE service_usage_id=?",Integer.class,usage.id())).isEqualTo(1);
        for(int i=0;i<25;i++) requestPatternAdmin.create(input);
        assertThat(requestPatternAdmin.list(row.client().id(),null,0).content()).hasSize(25);
        assertThat(requestPatternAdmin.list(row.client().id(),null,1).content()).hasSize(2);
    }
    @Test void requestPatternAdministrationRejectsMissingUsageAndMalformedExpressions() {
        var row=requestPatternAdmin.list(null,null,0).content().getFirst();
        int before=count("request_key_pattern");
        for(String path:java.util.List.of("a +", "a + a", "a|b", "a[0]", " ")) {
            assertThatThrownBy(()->requestPatternAdmin.create(new com.example.cacher.dto.RequestPatternDtos.Input(row.client().id(),row.externalService().id(),path,null)))
                    .isInstanceOfSatisfying(ProxyException.class,e->assertThat(e.getCode()).isEqualTo("INVALID_ITEM_PATH"));
        }
        assertThatThrownBy(()->requestPatternAdmin.create(new com.example.cacher.dto.RequestPatternDtos.Input(999999L,row.externalService().id(),"vkn",null)))
                .isInstanceOfSatisfying(ProxyException.class,e->assertThat(e.getCode()).isEqualTo("USAGE_REQUIRED"));
        assertThat(count("request_key_pattern")).isEqualTo(before);
        assertThat(count("cache_definition")).isEqualTo(2);
    }
    @Test void requestPatternAdministrationEnforcesPermissions() {
        var row=requestPatternAdmin.list(null,null,0).content().getFirst();
        var input=new com.example.cacher.dto.RequestPatternDtos.Input(row.client().id(),row.externalService().id(),"vkn",row.version());
        TestAgentAuthentication.permissions("reader",CACHE_READ);
        assertThat(requestPatternAdmin.list(null,null,0).content()).hasSize(2);
        assertThatThrownBy(()->requestPatternAdmin.create(input)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(()->requestPatternAdmin.update(row.id(),input)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(()->requestPatternAdmin.delete(row.id(),row.version())).isInstanceOf(AccessDeniedException.class);
        TestAgentAuthentication.permissions("none");
        assertThatThrownBy(()->requestPatternAdmin.list(null,null,0)).isInstanceOf(AccessDeniedException.class);
    }
    @Test void clientAdministrationCrudPreservesDescriptionAndChecksVersion() {
        var created = clientAdmin.create(new com.example.cacher.dto.ClientSystemDtos.Input(" NEW ", " Yeni İstemci ", null));
        assertThat(created.code()).isEqualTo("NEW");
        assertThat(created.name()).isEqualTo("Yeni İstemci");
        jdbc.update("UPDATE client_system SET description=N'Saklanacak açıklama' WHERE id=?", created.id());
        var updated = clientAdmin.update(created.id(), new com.example.cacher.dto.ClientSystemDtos.Input("NEW2", "Güncel İstemci", created.version()));
        assertThat(updated.version()).isGreaterThan(created.version());
        assertThat(jdbc.queryForObject("SELECT description FROM client_system WHERE id=?",String.class,created.id())).isEqualTo("Saklanacak açıklama");
        assertThatThrownBy(() -> clientAdmin.delete(created.id(), created.version())).isInstanceOfSatisfying(ProxyException.class,e -> assertThat(e.getCode()).isEqualTo("CLIENT_CHANGED"));
        assertThatThrownBy(() -> clientAdmin.update(created.id(), new com.example.cacher.dto.ClientSystemDtos.Input("NEW3","Stale",created.version())))
                .isInstanceOfSatisfying(ProxyException.class,e -> assertThat(e.getCode()).isEqualTo("CLIENT_CHANGED"));
        clientAdmin.delete(updated.id(),updated.version());
        assertThat(clientAdmin.list("NEW",0).content()).isEmpty();
    }
    @Test void clientAdministrationRejectsDuplicatesAndReferencedDeletes() {
        var erp = clientAdmin.list("erp",0).content().getFirst();
        assertThatThrownBy(() -> clientAdmin.create(new com.example.cacher.dto.ClientSystemDtos.Input("erp","Duplicate",null)))
                .isInstanceOfSatisfying(ProxyException.class,e -> assertThat(e.getCode()).isEqualTo("CLIENT_EXISTS"));
        assertThatThrownBy(() -> clientAdmin.update(erp.id(),new com.example.cacher.dto.ClientSystemDtos.Input("CRM","Duplicate",erp.version())))
                .isInstanceOfSatisfying(ProxyException.class,e -> assertThat(e.getCode()).isEqualTo("CLIENT_EXISTS"));
        assertThatThrownBy(() -> clientAdmin.delete(erp.id(),erp.version()))
                .isInstanceOfSatisfying(ProxyException.class,e -> assertThat(e.getCode()).isEqualTo("CLIENT_IN_USE"));
        assertThat(count("service_usage")).isEqualTo(2);
    }
    @Test void clientAdministrationFiltersAndPaginates() {
        for (int i=0;i<26;i++) clientAdmin.create(new com.example.cacher.dto.ClientSystemDtos.Input("TEST"+i,"İstemci "+i,null));
        assertThat(clientAdmin.list(" test ",0).content()).hasSize(25);
        assertThat(clientAdmin.list("test",0).totalElements()).isEqualTo(26);
        assertThat(clientAdmin.list("TEST",1).content()).hasSize(1);
        assertThat(clientAdmin.list("%",0).content()).isEmpty();
        assertThat(clientAdmin.list("_",0).content()).isEmpty();
        assertThatThrownBy(() -> clientAdmin.list(null,-1)).isInstanceOf(ProxyException.class);
    }
    @Test void clientAdministrationEnforcesPermissions() {
        var row=clientAdmin.list("ERP",0).content().getFirst();
        TestAgentAuthentication.permissions("reader", CACHE_READ);
        assertThat(clientAdmin.list(null,0).content()).hasSize(2);
        var input=new com.example.cacher.dto.ClientSystemDtos.Input("NEW","Name",row.version());
        assertThatThrownBy(() -> clientAdmin.create(input)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> clientAdmin.update(row.id(),input)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> clientAdmin.delete(row.id(),row.version())).isInstanceOf(AccessDeniedException.class);
        TestAgentAuthentication.permissions("none");
        assertThatThrownBy(() -> clientAdmin.list(null,0)).isInstanceOf(AccessDeniedException.class);
    }
    @Test void externalServiceAdministrationCrudPreservesDescriptionAndChecksVersion() {
        var created = serviceAdmin.create(new com.example.cacher.dto.ExternalServiceDtos.Input(" NEW ", " Yeni İstemci ", " http://localhost:9090/query ", null));
        assertThat(created.url()).isEqualTo("http://localhost:9090/query");
        assertThat(created.code()).isEqualTo("NEW");
        assertThat(created.name()).isEqualTo("Yeni İstemci");
        jdbc.update("UPDATE external_service SET description=N'Saklanacak açıklama', service_type=2, soap_action='test-action' WHERE id=?", created.id());
        var updated = serviceAdmin.update(created.id(), new com.example.cacher.dto.ExternalServiceDtos.Input("NEW2", "Güncel İstemci", "https://example.com/new", created.version()));
        assertThat(updated.url()).isEqualTo("https://example.com/new");
        assertThat(jdbc.queryForObject("SELECT soap_action FROM external_service WHERE id=?",String.class,created.id())).isEqualTo("test-action");
        assertThat(jdbc.queryForObject("SELECT service_type FROM external_service WHERE id=?",Integer.class,created.id())).isEqualTo(2);
        assertThat(updated.version()).isGreaterThan(created.version());
        assertThat(jdbc.queryForObject("SELECT description FROM external_service WHERE id=?",String.class,created.id())).isEqualTo("Saklanacak açıklama");
        assertThatThrownBy(() -> serviceAdmin.delete(created.id(), created.version())).isInstanceOfSatisfying(ProxyException.class,e -> assertThat(e.getCode()).isEqualTo("SERVICE_CHANGED"));
        assertThatThrownBy(() -> serviceAdmin.update(created.id(), new com.example.cacher.dto.ExternalServiceDtos.Input("NEW3","Stale","https://example.com/new",created.version())))
                .isInstanceOfSatisfying(ProxyException.class,e -> assertThat(e.getCode()).isEqualTo("SERVICE_CHANGED"));
        serviceAdmin.delete(updated.id(),updated.version());
        assertThat(serviceAdmin.list("NEW",0).content()).isEmpty();
    }
    @Test void externalServiceAdministrationRejectsDuplicatesAndReferencedDeletes() {
        var gib = serviceAdmin.list("gib",0).content().getFirst();
        assertThatThrownBy(() -> serviceAdmin.create(new com.example.cacher.dto.ExternalServiceDtos.Input("gib","Duplicate","http://localhost:9090/query",null)))
                .isInstanceOfSatisfying(ProxyException.class,e -> assertThat(e.getCode()).isEqualTo("SERVICE_EXISTS"));
        serviceAdmin.create(new com.example.cacher.dto.ExternalServiceDtos.Input("CRM","Other","http://localhost:9090/other",null));
        assertThatThrownBy(() -> serviceAdmin.update(gib.id(),new com.example.cacher.dto.ExternalServiceDtos.Input("CRM","Duplicate","http://localhost:9090/query",gib.version())))
                .isInstanceOfSatisfying(ProxyException.class,e -> assertThat(e.getCode()).isEqualTo("SERVICE_EXISTS"));
        assertThatThrownBy(() -> serviceAdmin.delete(gib.id(),gib.version()))
                .isInstanceOfSatisfying(ProxyException.class,e -> assertThat(e.getCode()).isEqualTo("SERVICE_IN_USE"));
        assertThat(count("service_usage")).isEqualTo(2);
    }
    @Test void externalServiceAdministrationFiltersAndPaginates() {
        for (int i=0;i<26;i++) serviceAdmin.create(new com.example.cacher.dto.ExternalServiceDtos.Input("TEST"+i,"İstemci "+i,"http://localhost:9090/query",null));
        assertThat(serviceAdmin.list(" test ",0).content()).hasSize(25);
        assertThat(serviceAdmin.list("test",0).totalElements()).isEqualTo(26);
        assertThat(serviceAdmin.list("TEST",1).content()).hasSize(1);
        assertThat(serviceAdmin.list("%",0).content()).isEmpty();
        assertThat(serviceAdmin.list("_",0).content()).isEmpty();
        assertThatThrownBy(() -> serviceAdmin.list(null,-1)).isInstanceOf(ProxyException.class);
    }
    @Test void externalServiceAdministrationEnforcesPermissions() {
        var row=serviceAdmin.list("GIB",0).content().getFirst();
        TestAgentAuthentication.permissions("reader", CACHE_READ);
        assertThat(serviceAdmin.list(null,0).content()).hasSize(1);
        var input=new com.example.cacher.dto.ExternalServiceDtos.Input("NEW","Name","http://localhost:9090/query",row.version());
        assertThatThrownBy(() -> serviceAdmin.create(input)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> serviceAdmin.update(row.id(),input)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> serviceAdmin.delete(row.id(),row.version())).isInstanceOf(AccessDeniedException.class);
        TestAgentAuthentication.permissions("none");
        assertThatThrownBy(() -> serviceAdmin.list(null,0)).isInstanceOf(AccessDeniedException.class);
    }
    @Test void externalServiceAdministrationRejectsInvalidUrls() {
        for (String url : java.util.List.of("/relative", "file:///tmp/file", "ftp://example.com/a", "https://", "http://host:99999/a", "https://user:pass@example.com/a", "https://example.com/a#fragment", "not a url")) {
            assertThatThrownBy(() -> serviceAdmin.create(new com.example.cacher.dto.ExternalServiceDtos.Input("NEW","Name",url,null)))
                    .isInstanceOfSatisfying(ProxyException.class,e -> assertThat(e.getCode()).isEqualTo("INVALID_SERVICE_URL"));
        }
        assertThat(count("external_service")).isEqualTo(1);
    }
    @Test void usageAdministrationFiltersCreatesUpdatesAndDeletesWithVersionChecks() {
        long serviceId=jdbc.queryForObject("SELECT id FROM external_service WHERE code='GIB'",Long.class);
        long erpId=jdbc.queryForObject("SELECT id FROM client_system WHERE code='ERP'",Long.class);
        assertThat(usageAdmin.list(erpId,serviceId,0).content()).hasSize(1);
        assertThat(usageAdmin.list(erpId,serviceId,0).content().getFirst().client().code()).isEqualTo("ERP");
        assertThat(usageAdmin.list(null,serviceId+1000,0).content()).isEmpty();
        assertThat(usageAdmin.options().clients()).hasSize(2);
        jdbc.update("INSERT INTO client_system(code,name) VALUES ('ADMINTEST',N'Test istemci')");
        long clientId=jdbc.queryForObject("SELECT id FROM client_system WHERE code='ADMINTEST'",Long.class);
        var input=new com.example.cacher.dto.ServiceUsageDtos.Input(clientId,serviceId,50L,100,200,null);
        var created=usageAdmin.create(input);
        assertThat(created.cacheSeconds()).isEqualTo(50);
        assertThat(created.connectTimeout()).isEqualTo(100);
        assertThat(created.socketTimeout()).isEqualTo(200);
        assertThatThrownBy(()->usageAdmin.create(input)).isInstanceOfSatisfying(ProxyException.class,e->assertThat(e.getCode()).isEqualTo("USAGE_EXISTS"));
        var update=new com.example.cacher.dto.ServiceUsageDtos.Input(clientId,serviceId,80L,null,300,created.version());
        var changed=usageAdmin.update(created.id(),update);
        assertThat(changed.version()).isGreaterThan(created.version());
        assertThat(changed.connectTimeout()).isNull();
        assertThat(changed.socketTimeout()).isEqualTo(300);
        assertThatThrownBy(()->usageAdmin.update(created.id(),update)).isInstanceOfSatisfying(ProxyException.class,e->assertThat(e.getCode()).isEqualTo("USAGE_CHANGED"));
        assertThatThrownBy(()->usageAdmin.delete(created.id(),created.version())).isInstanceOf(ProxyException.class);
        usageAdmin.delete(created.id(),changed.version());
        assertThat(usageAdmin.list(clientId,null,0).content()).isEmpty();
    }
    @Test void clientAndServiceDeletionRequestsCheckVersionsAndUsageBeforeCreatingApproval() {
        var base=existingWizard();
        TestAgentAuthentication.all("maker");
        for(var type:java.util.List.of(com.example.cacher.agent.OperationType.CLIENT_DEFINITION,com.example.cacher.agent.OperationType.EXTERNAL_SERVICE_DEFINITION)) {
            boolean client=type==com.example.cacher.agent.OperationType.CLIENT_DEFINITION;
            var target=client?base.client().existing():base.externalService().existing();
            assertThatThrownBy(()->definitionChanges.submit(type,com.example.cacher.agent.DefinitionChangeService.Action.DELETE,
                target.id(),target.version()+1,null,java.util.UUID.randomUUID()))
                .isInstanceOfSatisfying(ProxyException.class,error->assertThat(error.getCode()).isEqualTo(client?"CLIENT_CHANGED":"SERVICE_CHANGED"));
            assertThatThrownBy(()->definitionChanges.submit(type,com.example.cacher.agent.DefinitionChangeService.Action.DELETE,
                target.id(),target.version(),null,java.util.UUID.randomUUID()))
                .isInstanceOfSatisfying(ProxyException.class,error->{
                    assertThat(error.getStatus()).isEqualTo(org.springframework.http.HttpStatus.CONFLICT);
                    assertThat(error.getCode()).isEqualTo(client?"CLIENT_IN_USE":"SERVICE_IN_USE");
                    assertThat(error.getMessage()).contains("bayatlama");
                });
        }
        assertThat(count("cache_change")).isZero();
        assertThat(count("client_system")).isEqualTo(2);
        assertThat(count("external_service")).isEqualTo(1);
        assertThat(count("service_usage")).isEqualTo(2);
    }
    @Test void clientAndServiceDeletionRecheckUsagesAddedWhileApprovalIsPending() {
        var client=clientAdmin.create(new com.example.cacher.dto.ClientSystemDtos.Input("LATE_DELETE_CLIENT","Client",null));
        var service=serviceAdmin.create(new com.example.cacher.dto.ExternalServiceDtos.Input("LATE_DELETE_SERVICE","Service","http://localhost:9090/query",null));
        TestAgentAuthentication.all("maker");
        var clientRequest=definitionChanges.submit(com.example.cacher.agent.OperationType.CLIENT_DEFINITION,
            com.example.cacher.agent.DefinitionChangeService.Action.DELETE,client.id(),client.version(),null,java.util.UUID.randomUUID());
        var serviceRequest=definitionChanges.submit(com.example.cacher.agent.OperationType.EXTERNAL_SERVICE_DEFINITION,
            com.example.cacher.agent.DefinitionChangeService.Action.DELETE,service.id(),service.version(),null,java.util.UUID.randomUUID());
        usageAdmin.create(new com.example.cacher.dto.ServiceUsageDtos.Input(client.id(),service.id(),60L,null,null,null));
        TestAgentAuthentication.all("checker");
        assertThatThrownBy(()->changeRequests.approve(clientRequest.requestId(),0,null))
            .isInstanceOfSatisfying(ProxyException.class,error->assertThat(error.getCode()).isEqualTo("CLIENT_IN_USE"));
        assertThatThrownBy(()->changeRequests.approve(serviceRequest.requestId(),0,null))
            .isInstanceOfSatisfying(ProxyException.class,error->assertThat(error.getCode()).isEqualTo("SERVICE_IN_USE"));
        assertThat(changeRequests.get(clientRequest.requestId()).request().status()).isEqualTo(com.example.cacher.agent.ChangeStatus.PENDING_APPROVAL);
        assertThat(changeRequests.get(serviceRequest.requestId()).request().status()).isEqualTo(com.example.cacher.agent.ChangeStatus.PENDING_APPROVAL);
        assertThat(clientAdmin.list("LATE_DELETE_CLIENT",0).content()).hasSize(1);
        assertThat(serviceAdmin.list("LATE_DELETE_SERVICE",0).content()).hasSize(1);
        assertThat(usageAdmin.list(client.id(),service.id(),0).content()).hasSize(1);
    }
    @Test void usageDeletionRequestsRejectRelatedCachesOrDefinitionsBeforeCreatingApproval() {
        var existing=existingWizard();
        TestAgentAuthentication.all("maker");
        assertThatThrownBy(()->definitionChanges.submit(com.example.cacher.agent.OperationType.STALENESS_DEFINITION,
            com.example.cacher.agent.DefinitionChangeService.Action.DELETE,existing.usage().existing().id(),existing.usage().existing().version(),null,java.util.UUID.randomUUID()))
            .isInstanceOfSatisfying(ProxyException.class,error->{
                assertThat(error.getCode()).isEqualTo("USAGE_IN_USE");
                assertThat(error.getMessage()).contains("cache_definition");
            });
        assertThat(count("request_key_pattern")).isEqualTo(2);
        assertThat(count("response_key_pattern")).isEqualTo(2);
        for(int mask=1;mask<=3;mask++) {
            var client=clientAdmin.create(new com.example.cacher.dto.ClientSystemDtos.Input("DELETE_REF_"+mask,"Related",null));
            var row=usageAdmin.create(new com.example.cacher.dto.ServiceUsageDtos.Input(client.id(),existing.externalService().existing().id(),60L,null,null,null));
            if((mask&1)!=0) jdbc.update("INSERT INTO cache_definition(service_usage_id) VALUES (?)",row.id());
            if((mask&2)!=0) jdbc.update("INSERT INTO response_cache(service_usage_id,cache_key) VALUES (?,?)",row.id(),"related-"+mask);
            boolean hasDefinition=(mask&1)!=0,hasCache=(mask&2)!=0;
            int cacheCount=count("response_cache"),definitionCount=count("cache_definition");
            assertThatThrownBy(()->definitionChanges.submit(com.example.cacher.agent.OperationType.STALENESS_DEFINITION,
                com.example.cacher.agent.DefinitionChangeService.Action.DELETE,row.id(),row.version(),null,java.util.UUID.randomUUID()))
                .isInstanceOfSatisfying(ProxyException.class,error->{
                    assertThat(error.getStatus()).isEqualTo(org.springframework.http.HttpStatus.CONFLICT);
                    assertThat(error.getCode()).isEqualTo("USAGE_IN_USE");
                    if(hasDefinition) assertThat(error.getMessage()).contains("cache_definition"); else assertThat(error.getMessage()).doesNotContain("cache_definition");
                    if(hasCache) assertThat(error.getMessage()).contains("response_cache"); else assertThat(error.getMessage()).doesNotContain("response_cache");
                });
            assertThat(count("cache_change")).isZero();
            assertThat(count("response_cache")).isEqualTo(cacheCount);
            assertThat(count("cache_definition")).isEqualTo(definitionCount);
            assertThat(usageAdmin.list(client.id(),null,0).content()).hasSize(1);
        }
    }
    @Test void unreferencedUsageDeletionIsSubmittedThenAppliedOnlyAfterApproval() {
        var base=existingWizard();
        var client=clientAdmin.create(new com.example.cacher.dto.ClientSystemDtos.Input("DELETE_FREE","Free",null));
        var row=usageAdmin.create(new com.example.cacher.dto.ServiceUsageDtos.Input(client.id(),base.externalService().existing().id(),60L,null,null,null));
        TestAgentAuthentication.all("maker");
        assertThatThrownBy(()->definitionChanges.submit(com.example.cacher.agent.OperationType.STALENESS_DEFINITION,
            com.example.cacher.agent.DefinitionChangeService.Action.DELETE,row.id(),row.version()+1,null,java.util.UUID.randomUUID()))
            .isInstanceOfSatisfying(ProxyException.class,error->assertThat(error.getCode()).isEqualTo("USAGE_CHANGED"));
        assertThat(count("cache_change")).isZero();
        var key=java.util.UUID.randomUUID();
        var pending=definitionChanges.submit(com.example.cacher.agent.OperationType.STALENESS_DEFINITION,
            com.example.cacher.agent.DefinitionChangeService.Action.DELETE,row.id(),row.version(),null,key);
        assertThat(pending.status()).isEqualTo(com.example.cacher.agent.ChangeStatus.PENDING_APPROVAL);
        assertThat(usageAdmin.list(client.id(),null,0).content()).hasSize(1);
        assertThat(definitionChanges.submit(com.example.cacher.agent.OperationType.STALENESS_DEFINITION,
            com.example.cacher.agent.DefinitionChangeService.Action.DELETE,row.id(),row.version(),null,key)).isEqualTo(pending);
        assertThat(count("cache_change")).isEqualTo(1);
        TestAgentAuthentication.all("checker");
        changeRequests.approve(pending.requestId(),0,null);
        assertThat(usageAdmin.list(client.id(),null,0).content()).isEmpty();
    }
    @Test void usageDeletionRechecksRelationsAddedWhileApprovalIsPending() {
        var base=existingWizard();
        for(String relation:java.util.List.of("cache_definition","response_cache")) {
            var client=clientAdmin.create(new com.example.cacher.dto.ClientSystemDtos.Input("LATE_"+relation,"Late relation",null));
            var row=usageAdmin.create(new com.example.cacher.dto.ServiceUsageDtos.Input(client.id(),base.externalService().existing().id(),60L,null,null,null));
            TestAgentAuthentication.all("maker");
            var pending=definitionChanges.submit(com.example.cacher.agent.OperationType.STALENESS_DEFINITION,
                com.example.cacher.agent.DefinitionChangeService.Action.DELETE,row.id(),row.version(),null,java.util.UUID.randomUUID());
            jdbc.update("INSERT INTO "+relation+"(service_usage_id) VALUES (?)",row.id());
            TestAgentAuthentication.all("checker");
            assertThatThrownBy(()->changeRequests.approve(pending.requestId(),0,null))
                .isInstanceOfSatisfying(ProxyException.class,error->assertThat(error.getCode()).isEqualTo("USAGE_IN_USE"));
            assertThat(usageAdmin.list(client.id(),null,0).content()).hasSize(1);
            assertThat(changeRequests.get(pending.requestId()).request().status()).isEqualTo(com.example.cacher.agent.ChangeStatus.PENDING_APPROVAL);
        }
    }
    @Test void referencedUsageCanChangeDurationsButCannotBeDeletedOrReassigned() {
        var row=usageAdmin.list(null,null,0).content().getFirst();
        assertThatThrownBy(()->usageAdmin.delete(row.id(),row.version())).isInstanceOfSatisfying(ProxyException.class,e->assertThat(e.getCode()).isEqualTo("USAGE_IN_USE"));
        var other=usageAdmin.options().clients().stream().filter(c->c.id()!=row.client().id()).findFirst().orElseThrow();
        assertThatThrownBy(()->usageAdmin.update(row.id(),new com.example.cacher.dto.ServiceUsageDtos.Input(other.id(),row.externalService().id(),100L,10,20,row.version())))
                .isInstanceOfSatisfying(ProxyException.class,e->assertThat(e.getCode()).isEqualTo("USAGE_IN_USE"));
        proxy.execute(row.client().code(),"GIB",request());
        var before=jdbc.queryForMap("SELECT id, created_at, response_content FROM response_cache");
        var updated=usageAdmin.update(row.id(),new com.example.cacher.dto.ServiceUsageDtos.Input(row.client().id(),row.externalService().id(),100L,10,20,row.version()));
        assertThat(updated.cacheSeconds()).isEqualTo(100);
        assertThat(jdbc.queryForMap("SELECT id, created_at, response_content FROM response_cache")).isEqualTo(before);
    }
    @Test void usageAdministrationEnforcesReadAndUpdatePermissions() {
        var row=usageAdmin.list(null,null,0).content().getFirst();
        var input=new com.example.cacher.dto.ServiceUsageDtos.Input(row.client().id(),row.externalService().id(),50L,1,1,row.version());
        TestAgentAuthentication.permissions("reader",CACHE_READ);
        assertThat(usageAdmin.list(null,null,0).content()).hasSize(2);
        assertThatThrownBy(()->usageAdmin.create(input)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(()->usageAdmin.update(row.id(),input)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(()->usageAdmin.delete(row.id(),row.version())).isInstanceOf(AccessDeniedException.class);
        TestAgentAuthentication.authorities("no-access");
        assertThatThrownBy(()->usageAdmin.list(null,null,0)).isInstanceOf(AccessDeniedException.class);
    }
    private void clearPatterns() {
        jdbc.update("DELETE FROM response_item_path_value");
        jdbc.update("DELETE FROM response_key_pattern");
        jdbc.update("DELETE FROM request_key_pattern");
        jdbc.update("DELETE FROM cache_definition");
    }
    private void configurePatterns(String requestPath, int ordered, String responsePath, String expected) {
        clearPatterns();
        jdbc.update("INSERT INTO cache_definition(service_usage_id) SELECT id FROM service_usage");
        if (requestPath != null) {
            jdbc.update("INSERT INTO request_key_pattern(cache_definition_id,item_path,pattern_order) SELECT id,?,? FROM cache_definition",
                    requestPath, ordered);
        }
        if (responsePath != null) {
            jdbc.update("INSERT INTO response_key_pattern(cache_definition_id,item_path,pattern_order) SELECT id,?,? FROM cache_definition",
                    responsePath, ordered);
            if (expected != null) {
                jdbc.update("INSERT INTO response_item_path_value(response_key_pattern,item_path_value) SELECT id,? FROM response_key_pattern", expected);
            }
        }
    }
    @Test void samePatternKeyIsIsolatedAcrossClientsAndIgnoresUnselectedFieldsWithinEachUsage() {
        configurePatterns("kimlikTipi + kimlikNo", 0, "result", "başarılı");
        jdbc.update("UPDATE request_key_pattern SET item_path='kimlikNo + kimlikTipi' WHERE cache_definition_id IN "
                + "(SELECT d.id FROM cache_definition d JOIN service_usage u ON u.id=d.service_usage_id JOIN client_system c ON c.id=u.client_system_id WHERE c.code='CRM')");
        var first = new ProxyRequest(mapper.readTree("{\"kimlikTipi\":6,\"kimlikNo\":\"12300098706\",\"name\":\"Ali\"}"));
        var second = new ProxyRequest(mapper.readTree("{\"kimlikNo\":\"12300098706\",\"kimlikTipi\":6,\"name\":\"Veli\"}"));
        assertThat(proxy.execute("ERP", "GIB", first).cached()).isFalse();
        assertThat(proxy.execute("CRM", "GIB", second).cached()).isFalse();
        assertThat(proxy.execute("ERP", "GIB", second).cached()).isTrue();
        assertThat(proxy.execute("CRM", "GIB", first).cached()).isTrue();
        assertThat(calls.get()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT response_cache_id) FROM request_log", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT cache_key FROM response_cache", String.class)).containsExactly("12300098706|6","12300098706|6");
        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT service_usage_id) FROM response_cache",Integer.class)).isEqualTo(2);
        proxy.execute("CRM", "GIB", new ProxyRequest(mapper.readTree("{\"kimlikNo\":\"12300098707\",\"kimlikTipi\":6}")));
        assertThat(calls.get()).isEqualTo(3);
        assertThat(count("response_cache")).isEqualTo(3);
        assertAllLogsLinked();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"NO_DEFINITION", "EMPTY_DEFINITION", "REQUEST_ONLY", "RESPONSE_ONLY"})
    void incompletePatternsBypassExistingCacheAndNeverWriteNewCache(String mode) {
        proxy.execute("ERP", "GIB", request());
        var before = jdbc.queryForMap("SELECT id, created_at, version, response_content FROM response_cache");
        if (!mode.equals("RESPONSE_ONLY")) {
            jdbc.update("DELETE FROM response_item_path_value");
            jdbc.update("DELETE FROM response_key_pattern");
        }
        if (!mode.equals("REQUEST_ONLY")) jdbc.update("DELETE FROM request_key_pattern");
        if (mode.equals("NO_DEFINITION")) jdbc.update("DELETE FROM cache_definition");
        responseBody = "Dış servisten doğrudan yanıt";
        contentType = "text/plain";
        var oldKeyResponse = proxy.execute("CRM", "GIB", request());
        var newKeyResponse = proxy.execute("CRM", "GIB", new ProxyRequest(mapper.readTree("{\"vkn\":\"456\"}")));
        for (var response : java.util.List.of(oldKeyResponse, newKeyResponse)) {
            assertThat(response.cached()).isFalse();
            assertThat(response.content()).isEqualTo(responseBody);
            assertThat(response.statusCode()).isEqualTo(200);
        }
        assertThat(calls.get()).isEqualTo(3);
        assertThat(count("response_cache")).isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT id, created_at, version, response_content FROM response_cache")).isEqualTo(before);
        assertThat(count("request_log")).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM request_log WHERE client_system_code='CRM' AND response_cache_id IS NOT NULL", Integer.class)).isZero();
    }
    @Test void patternsOfAnotherClientDoNotEnableCacheForUnconfiguredUsage() {
        proxy.execute("ERP", "GIB", request());
        jdbc.update("DELETE FROM request_key_pattern WHERE cache_definition_id IN (SELECT d.id FROM cache_definition d JOIN service_usage u ON u.id=d.service_usage_id JOIN client_system c ON c.id=u.client_system_id WHERE c.code='CRM')");
        assertThat(proxy.execute("CRM", "GIB", request()).cached()).isFalse();
        assertThat(proxy.execute("ERP", "GIB", request()).cached()).isTrue();
        assertThat(calls.get()).isEqualTo(2);
        assertThat(count("response_cache")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT response_cache_id FROM request_log WHERE client_system_code='CRM'", Long.class)).isNull();
    }
    @Test void literalKeysPreserveUnicodeLongValuesCaseAndTrailingSpaces() {
        configurePatterns("vkn", 1, "result", null);
        var identities = java.util.List.of("I", "ı", "İ", "i", "a", "a ", "Örnek".repeat(1000), "");
        for (String identity : identities) {
            var body = new ProxyRequest(mapper.createObjectNode().put("vkn", identity));
            assertThat(proxy.execute("ERP", "GIB", body).cached()).isFalse();
            assertThat(proxy.execute("ERP", "GIB", body).cached()).isTrue();
        }
        assertThat(calls.get()).isEqualTo(identities.size());
        assertThat(jdbc.queryForList("SELECT cache_key FROM response_cache", String.class)).containsExactlyInAnyOrderElementsOf(identities);
        assertAllLogsLinked();
    }
    @Test void identicalLiteralKeysAreIsolatedByExternalService() {
        jdbc.update("INSERT INTO external_service(code,url) SELECT 'MERSIS',url FROM external_service WHERE code='GIB'");
        jdbc.update("INSERT INTO service_usage(client_system_id,external_service_id,retention_interval_duration) SELECT c.id,e.id,60 FROM client_system c CROSS JOIN external_service e WHERE e.code='MERSIS'");
        configurePatterns("vkn", 1, "service", null);
        responseBody = "{\"service\":\"GIB\"}";
        proxy.execute("ERP", "GIB", request());
        responseBody = "{\"service\":\"MERSIS\"}";
        assertThat(proxy.execute("ERP", "MERSIS", request()).cached()).isFalse();
        assertThat(proxy.execute("ERP", "GIB", request()).content()).contains("GIB");
        assertThat(proxy.execute("ERP", "MERSIS", request()).content()).contains("MERSIS");
        assertThat(jdbc.queryForList("SELECT cache_key FROM response_cache", String.class)).containsExactly("123", "123");
        assertThat(calls.get()).isEqualTo(2);
        assertAllLogsLinked();
    }
    @Test void literalKeyCanBeRecreatedAfterOldCacheAndLogsAreCleared() {
        proxy.execute("ERP", "GIB", request());
        var oldKey = jdbc.queryForObject("SELECT cache_key FROM response_cache", String.class);
        jdbc.update("DELETE FROM request_log");
        jdbc.update("DELETE FROM response_cache");
        configurePatterns("vkn", 1, "result", null);
        responseBody = "{\"result\":\"pattern response\"}";
        var body = new ProxyRequest(mapper.createObjectNode().put("vkn", oldKey));
        assertThat(proxy.execute("ERP", "GIB", body).cached()).isFalse();
        var hit = proxy.execute("ERP", "GIB", body);
        assertThat(hit.cached()).isTrue();
        assertThat(hit.content()).isEqualTo(responseBody);
        assertThat(jdbc.queryForList("SELECT cache_key FROM response_cache", String.class)).containsExactly(oldKey);
        assertAllLogsLinked();
        assertThat(calls.get()).isEqualTo(2);
    }
    @Test void missingOrInvalidPatternFieldsBypassCacheAndReturnUpstreamResponse() throws Exception {
        configurePatterns("kimlikTipi + kimlikNo", 1, "islemSonucu", "BAŞARILI");
        // Even a response that does not match cache rules passes through on this bypass path.
        contentType = "text/plain";
        responseBody = "Dış servis yanıtı";
        var client = HttpClient.newHttpClient();
        for (String body : java.util.List.of("{\"kimlikTipi\":6}",
                "{\"kimlikTipi\":6,\"kimlikNo\":null}",
                "{\"kimlikTipi\":6,\"kimlikNo\":{}}",
                "{\"kimlikTipi\":6,\"kimlikNo\":[]}", "{\"kimlikTipi\":6}",
                "{\"kimlikTipi\":6,\"kimlikNo\":\"123|456\"}")) {
            var httpRequest = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/service-calls/ERP/GIB"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            var response = client.send(httpRequest, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).isEqualTo(responseBody);
            assertThat(response.headers().firstValue("X-Cache")).contains("MISS");
            assertThat(response.headers().firstValue("Content-Type").orElseThrow()).startsWith("text/plain");
            assertThat(upstreamBody).isEqualTo(body);
        }
        assertThat(calls.get()).isEqualTo(6);
        assertThat(count("request_log")).isEqualTo(6);
        assertThat(count("response_cache")).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM request_log WHERE response_cache_id IS NOT NULL", Integer.class)).isZero();
    }
    @Test void requestPatternBypassDoesNotChangeExistingCache() {
        configurePatterns("vkn", 1, "result", null);
        proxy.execute("ERP", "GIB", request());
        var before = jdbc.queryForMap("SELECT id, created_at, version, response_content FROM response_cache");
        responseBody = "{\"result\":\"farklı yanıt\"}";
        status = 201;
        var response = proxy.execute("CRM", "GIB", new ProxyRequest(mapper.readTree("{}")));
        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(response.content()).isEqualTo(responseBody);
        assertThat(response.cached()).isFalse();
        assertThat(calls.get()).isEqualTo(2);
        assertThat(jdbc.queryForMap("SELECT id, created_at, version, response_content FROM response_cache")).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT response_cache_id FROM request_log WHERE client_system_code='CRM'", Long.class)).isNull();
    }
    @Test void requestPatternBypassStillHandlesNetworkFailureAndPreservesLog() {
        configurePatterns("vkn", 1, "result", null);
        server.stop(0);
        assertThatThrownBy(() -> proxy.execute("ERP", "GIB", new ProxyRequest(mapper.readTree("{}"))))
                .isInstanceOfSatisfying(ProxyException.class, ex -> assertThat(ex.getStatus().value()).isEqualTo(502));
        assertThat(count("request_log")).isEqualTo(1);
        assertThat(count("response_cache")).isZero();
        assertThat(jdbc.queryForObject("SELECT response_cache_id FROM request_log", Long.class)).isNull();
    }
    @Test void unmatchedResponseIsReturnedUnchangedWithoutCacheOrLogLink() {
        configurePatterns("vkn", 1, "islemSonucu + kod", "BAŞARILI|00");
        responseBody = "{\"islemSonucu\":\"HATALI\",\"kod\":\"01\"}";
        var response = proxy.execute("ERP", "GIB", request());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.content()).isEqualTo(responseBody);
        assertThat(response.cached()).isFalse();
        proxy.execute("CRM", "GIB", request());
        assertThat(calls.get()).isEqualTo(2);
        assertThat(count("response_cache")).isZero();
        assertThat(count("request_log")).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM request_log WHERE response_cache_id IS NOT NULL", Integer.class)).isZero();
    }
    @Test void missingResponseFieldFailsButValidTupleCanLaterBeCached() {
        configurePatterns("vkn", 1, "islemSonucu + kod", "BAŞARILI|00");
        assertThatThrownBy(() -> proxy.execute("ERP", "GIB", request()))
                .isInstanceOfSatisfying(ProxyException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo("RESPONSE_PATTERN_MISMATCH");
                    assertThat(ex.getStatus().value()).isEqualTo(502);
                    assertThat(ex.getMessage()).contains("islemSonucu");
                });
        assertThat(count("response_cache")).isZero();
        responseBody = "{\"islemSonucu\":\"BAŞARILI\",\"kod\":\"00\"}";
        assertThat(proxy.execute("ERP", "GIB", request()).cached()).isFalse();
        assertThat(proxy.execute("ERP", "GIB", request()).cached()).isTrue();
        assertThat(calls.get()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM request_log WHERE response_cache_id IS NOT NULL", Integer.class)).isEqualTo(2);
    }
    @Test void malformedResponseValueConfigurationFailsBeforePaidCall() {
        configurePatterns("vkn", 1, "islemSonucu + kod", "BAŞARILI");
        assertThatThrownBy(() -> proxy.execute("ERP", "GIB", request()))
                .isInstanceOfSatisfying(ProxyException.class, ex ->
                        assertThat(ex.getCode()).isEqualTo("CACHE_PATTERN_CONFIGURATION_ERROR"));
        assertThat(calls.get()).isZero();
        assertThat(count("request_log")).isEqualTo(1);
        assertThat(count("response_cache")).isZero();
    }
    @Test void cachedResponseMustPassCurrentPatternsBeforeItCanBeReused() {
        configurePatterns("vkn", 1, "result", "başarılı");
        proxy.execute("ERP", "GIB", request());
        jdbc.update("UPDATE response_item_path_value SET item_path_value=N'değişti'");
        var response = proxy.execute("CRM", "GIB", request());
        assertThat(response.cached()).isFalse();
        assertThat(response.content()).isEqualTo(responseBody);
        assertThat(calls.get()).isEqualTo(2);
        assertThat(count("response_cache")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT response_cache_id FROM request_log WHERE client_system_code='CRM'", Long.class)).isNull();
    }
    @Test void unmatchedRefreshPreservesOldCacheVersionAndTimestamp() {
        configurePatterns("vkn", 1, "result", "başarılı");
        proxy.execute("ERP", "GIB", request());
        jdbc.update("UPDATE response_cache SET created_at=?", utc(java.time.Instant.now().minusSeconds(61)));
        var before = jdbc.queryForMap("SELECT created_at, version, response_content FROM response_cache");
        responseBody = "{\"result\":\"hatalı\"}";
        assertThat(proxy.execute("CRM", "GIB", request()).content()).isEqualTo(responseBody);
        assertThat(jdbc.queryForMap("SELECT created_at, version, response_content FROM response_cache")).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT response_cache_id FROM request_log WHERE client_system_code='CRM'", Long.class)).isNull();
    }
    @Test void definitionGraphPreservesUnicodeRelationshipsOrderingAndOptimisticLocking() {
        clearPatterns();
        long serviceId = jdbc.queryForObject("SELECT id FROM external_service WHERE code='GIB'", Long.class);
        long usageId = jdbc.queryForObject("SELECT MIN(id) FROM service_usage", Long.class);
        var transaction = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        String expectedValue = "Türkçe faaliyet değeri: İŞĞüçö".repeat(300);
        Long requestId = transaction.execute(status -> {
            var system = externalSystems.save(new ExternalSystem("REVENUE", "Gelir İdaresi", "Dış sistem açıklaması"));
            var service = entityManager.find(ExternalService.class, serviceId);
            service.setExternalSystem(system);
            var definition = cacheDefinitions.save(new CacheDefinition(entityManager.getReference(ServiceUsage.class, usageId),
                    "GİB tanımı", "Kimlik ve faaliyet sorgusu", 1));
            var second = requestPatterns.save(new RequestKeyPattern(definition, "$.kullaniciKodu", 0, 7, 9, "urn:örnek:şema"));
            var first = requestPatterns.save(new RequestKeyPattern(definition, "$.kimlikNo", 1, 7, 9, null));
            var response = responsePatterns.save(new ResponseKeyPattern(definition, "$.items", 1, 1));
            var value = responseValues.save(new ResponseItemPathValue(response, expectedValue));
            entityManager.flush();
            entityManager.clear();

            var stored = cacheDefinitions.findByServiceUsageIdOrderByIdAsc(usageId).getFirst();
            assertThat(stored.getName()).isEqualTo("GİB tanımı");
            assertThat(stored.getDescription()).isEqualTo("Kimlik ve faaliyet sorgusu");
            assertThat(stored.getPatternsOrdered()).isEqualTo(1);
            assertThat(stored.getVersion()).isZero();
            assertThat(stored.getServiceUsage().getExternalService().getExternalSystem().getName()).isEqualTo("Gelir İdaresi");
            assertThat(stored.getServiceUsage().getExternalService().getExternalSystemId()).isEqualTo(system.getId());
            assertThat(externalSystems.findByCode("REVENUE")).isPresent();
            var ordered = requestPatterns.findByCacheDefinitionIdOrderByIdAsc(definition.getId());
            assertThat(ordered).extracting(RequestKeyPattern::getId).containsExactly(second.getId(), first.getId());
            assertThat(ordered.getFirst().getXmlNamespace()).isEqualTo("urn:örnek:şema");
            assertThat(ordered.getFirst().getRequestKeyPatternItemType()).isEqualTo(7);
            assertThat(ordered.getFirst().getRequestKeyPatternRegion()).isEqualTo(9);
            var storedResponse = responsePatterns.findByCacheDefinitionIdOrderByIdAsc(definition.getId()).getFirst();
            assertThat(storedResponse.getCheckItemPathValue()).isEqualTo(1);
            var storedValue = responseValues.findByResponseKeyPatternIdOrderByIdAsc(response.getId()).getFirst();
            assertThat(storedValue.getId()).isEqualTo(value.getId());
            assertThat(storedValue.getItemPathValue()).isEqualTo(expectedValue);
            assertThat(storedValue.getResponseKeyPattern().getCacheDefinition().getId()).isEqualTo(definition.getId());
            return first.getId();
        });
        var stale = requestPatterns.findById(requestId).orElseThrow();
        transaction.executeWithoutResult(status -> entityManager.find(RequestKeyPattern.class, requestId).setPatternOrder(0));
        assertThat(requestPatterns.findById(requestId).orElseThrow().getVersion()).isEqualTo(1);
        stale.setPatternOrder(1);
        assertThatThrownBy(() -> requestPatterns.saveAndFlush(stale))
                .isInstanceOf(org.springframework.orm.ObjectOptimisticLockingFailureException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM cache_definition"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM external_system"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(count("response_item_path_value")).isEqualTo(1);
    }
    @Test void hitExpiryAndClientIsolation() {
        assertThat(proxy.execute("ERP", "GIB", request()).cached()).isFalse();
        assertThat(proxy.execute("ERP", "GIB", request()).cached()).isTrue();
        assertThat(calls.get()).isEqualTo(1);
        jdbc.update("UPDATE response_cache SET created_at = ?", utc(java.time.Instant.now().minusSeconds(61)));
        assertThat(proxy.execute("ERP", "GIB", request()).cached()).isFalse();
        assertThat(proxy.execute("CRM", "GIB", request()).cached()).isFalse();
        assertThat(calls.get()).isEqualTo(3);
        assertThat(count("response_cache")).isEqualTo(2);
        assertThat(count("request_log")).isEqualTo(4);
        assertAllLogsLinked();
    }
    private void assertAllLogsLinked() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM request_log l JOIN response_cache c ON c.id=l.response_cache_id WHERE l.query_result_date IS NOT NULL", Integer.class))
            .isEqualTo(count("request_log"));
    }
    @Test void non200SuccessKeepsLogWithoutCacheLink() {
        status = 201;
        assertThat(proxy.execute("ERP", "GIB", request()).statusCode()).isEqualTo(201);
        assertThat(count("request_log")).isEqualTo(1);
        assertThat(count("response_cache")).isZero();
        assertThat(jdbc.queryForObject("SELECT response_cache_id FROM request_log", Long.class)).isNull();
    }
    @Test void nonJson200IsCachedLinkedAndPreservesContentType() {
        contentType = "text/plain";
        var first = proxy.execute("ERP", "GIB", request());
        var hit = proxy.execute("ERP", "GIB", request());
        assertThat(hit.cached()).isTrue();
        assertThat(hit.content()).isEqualTo(first.content());
        assertThat(hit.contentType()).isEqualTo(first.contentType()).startsWith("text/plain");
        assertThat(calls.get()).isEqualTo(1);
        assertAllLogsLinked();
    }
    @Test void failedRefreshDoesNotLinkFailedRequestToOldCache() {
        proxy.execute("ERP", "GIB", request());
        jdbc.update("UPDATE response_cache SET created_at = ?", utc(java.time.Instant.now().minusSeconds(61)));
        status = 500;
        assertThatThrownBy(() -> proxy.execute("CRM", "GIB", request())).isInstanceOf(ProxyException.class);
        assertThat(jdbc.queryForObject("SELECT response_cache_id FROM request_log WHERE client_system_code='ERP'", Long.class)).isNotNull();
        assertThat(jdbc.queryForObject("SELECT response_cache_id FROM request_log WHERE client_system_code='CRM'", Long.class)).isNull();
    }
    @Test void numericCompositeLogKeyAndCacheVersionArePersisted() {
        proxy.execute("ERP", "GIB", request());
        var log = logs.findAll().getFirst();
        assertThat(log.getId()).isPositive();
        assertThat(logs.findById(new com.example.cacher.entity.RequestLogId(log.getId(), log.getQueryDate())))
            .isPresent();
        assertThat(log.getClientSystemCode()).isEqualTo("ERP");
        assertThat(log.getExternalServiceCode()).isEqualTo("GIB");
        long version = jdbc.queryForObject("SELECT version FROM response_cache", Long.class);
        jdbc.update("UPDATE response_cache SET created_at = ?", utc(java.time.Instant.now().minusSeconds(61)));
        proxy.execute("ERP", "GIB", request());
        assertThat(jdbc.queryForObject("SELECT version FROM response_cache", Long.class)).isEqualTo(version + 1);
    }
    @Test void usageIsResolvedPerClientAndValidityWindow() {
        jdbc.update("UPDATE service_usage SET end_date = ? WHERE client_system_id = (SELECT id FROM client_system WHERE code = 'ERP')",
            utc(java.time.Instant.now().minusSeconds(1)));
        assertThatThrownBy(() -> proxy.execute("ERP", "GIB", request())).isInstanceOf(ProxyException.class);
        assertThat(proxy.execute("CRM", "GIB", request()).cached()).isFalse();
        assertThat(calls.get()).isEqualTo(1);
    }
    @Test void failedCallKeepsLogButDoesNotCache() {
        status = 500;
        assertThatThrownBy(() -> proxy.execute("ERP", "GIB", request())).isInstanceOf(ProxyException.class);
        assertThat(count("request_log")).isEqualTo(1);
        assertThat(count("response_cache")).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM request_log WHERE response_cache_id IS NOT NULL", Integer.class)).isZero();
    }
    @Test void networkFailureKeepsLog() {
        server.stop(0);
        assertThatThrownBy(() -> proxy.execute("ERP", "GIB", request())).isInstanceOf(ProxyException.class);
        assertThat(count("request_log")).isEqualTo(1);
        assertThat(count("response_cache")).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM request_log WHERE response_cache_id IS NOT NULL", Integer.class)).isZero();
    }
    @Test void concurrentRequestsMakeOnePaidCallPerUsage() throws Exception {
        configurePatterns("vkn", 1, "result", null);
        try (var executor = Executors.newFixedThreadPool(6)) {
            CountDownLatch start = new CountDownLatch(1);
            var tasks = new java.util.ArrayList<Future<?>>();
            for (int i = 0; i < 6; i++) {
                String client = i % 2 == 0 ? "ERP" : "CRM";
                tasks.add(executor.submit(() -> { start.await(); return proxy.execute(client, "GIB", request()); }));
            }
            start.countDown();
            for (var task : tasks) task.get(30, TimeUnit.SECONDS);
        }
        assertThat(calls.get()).isEqualTo(2);
        assertThat(count("request_log")).isEqualTo(6);
        assertAllLogsLinked();
        assertThat(count("response_cache")).isEqualTo(2);
    }
    @Test void zeroTtlDoesNotReuseResponse() {
        jdbc.update("UPDATE service_usage SET retention_interval_duration = 0");
        proxy.execute("ERP", "GIB", request()); proxy.execute("ERP", "GIB", request());
        assertThat(calls.get()).isEqualTo(2);
        assertThat(count("response_cache")).isEqualTo(1);
    }
    @Test void unknownClientIsLoggedWithoutExternalCall() {
        assertThatThrownBy(() -> proxy.execute("UNKNOWN", "GIB", request()))
            .isInstanceOf(ProxyException.class);
        assertThat(count("request_log")).isEqualTo(1);
        assertThat(calls.get()).isZero();
    }
    @Test void unknownServiceIsLoggedWithoutExternalCall() {
        assertThatThrownBy(() -> proxy.execute("ERP", "MISSING", request()))
            .isInstanceOf(ProxyException.class);
        assertThat(count("request_log")).isEqualTo(1);
        assertThat(calls.get()).isZero();
    }
    @Test void endpointReturnsRawBodyAndValidatesInput() throws Exception {
        var client = HttpClient.newHttpClient();
        var url = URI.create("http://localhost:"+port+"/api/v1/service-calls/ERP/GIB");
        var request = HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(10))
            .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(request().body()))).build();
        var first = client.send(request, HttpResponse.BodyHandlers.ofString());
        var second = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(first.statusCode()).isEqualTo(200);
        assertThat(first.body()).isEqualTo("{\"result\":\"başarılı\"}");
        assertThat(second.headers().firstValue("X-Cache")).contains("HIT");
        assertThat(upstreamBody).isEqualTo(request().body().toString());
        assertThat(logs.findAll()).allSatisfy(log -> {
            assertThat(log.getClientSystemCode()).isEqualTo("ERP");
            assertThat(log.getExternalServiceCode()).isEqualTo("GIB");
            assertThat(mapper.readTree(log.getRequestContent())).isEqualTo(request().body());
        });
        var invalid = HttpRequest.newBuilder(url).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{")).build();
        assertThat(client.send(invalid, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(400);
    }
    @Test void endpointRejectsInvalidPathAndMissingOrNullBody() throws Exception {
        var client = HttpClient.newHttpClient();
        String base = "http://localhost:" + port + "/api/v1/service-calls/";
        for (String path : java.util.List.of("a".repeat(65) + "/GIB", "ERP/" + "a".repeat(65), "%20/GIB")) {
            var request = HttpRequest.newBuilder(URI.create(base + path)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{}")).build();
            assertThat(client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(400);
        }
        for (String body : java.util.List.of("", "null")) {
            var request = HttpRequest.newBuilder(URI.create(base + "ERP/GIB")).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            assertThat(client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(400);
        }
        assertThat(calls.get()).isZero();
        assertThat(count("request_log")).isZero();
    }

    @Test void cleanupDeletesExpiredAtBoundaryButKeepsFreshAndPreservesLogs() {
        proxy.execute("ERP", "GIB", request());
        long usageId = jdbc.queryForObject("SELECT service_usage_id FROM response_cache", Long.class);
        long cacheId = jdbc.queryForObject("SELECT id FROM response_cache", Long.class);
        var now = java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        assertAllLogsLinked();
        jdbc.update("UPDATE response_cache SET created_at = ?", utc(now.minusSeconds(60)));
        jdbc.update("INSERT INTO response_cache(created_at,cache_key,response_content,service_usage_id) VALUES (?,?,?,?)",
            utc(now.minusSeconds(59)), "fresh", "{}", usageId);
        assertThat(cleanupBatch.deleteBatch(usageId, now)).isEqualTo(1);
        assertThat(count("response_cache")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT cache_key FROM response_cache", String.class)).isEqualTo("fresh");
        assertThat(count("request_log")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM request_log WHERE response_cache_id IS NULL", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT version FROM request_log", Long.class)).isEqualTo(2);
    }

    @Test void cleanupUsesBoundedBatchesAndContinuesNextRun() {
        proxy.execute("ERP", "GIB", request());
        long usageId = jdbc.queryForObject("SELECT service_usage_id FROM response_cache", Long.class);
        var expired = utc(java.time.Instant.now().minusSeconds(61));
        jdbc.update("UPDATE response_cache SET created_at = ?", expired);
        for (int i = 0; i < 4; i++) jdbc.update(
            "INSERT INTO response_cache(created_at,cache_key,response_content,service_usage_id) VALUES (?,?,?,?)",
            expired, "expired-" + i, "{}", usageId);
        assertThat(cleanup.cleanupExpired()).isEqualTo(4); // two batches of two
        assertThat(count("response_cache")).isEqualTo(1);
        assertThat(cleanup.cleanupExpired()).isEqualTo(1);
        assertThat(cleanup.cleanupExpired()).isZero();
    }

    @Test void cleanupRemovesDisabledTtlAndMissingCreationDates() {
        for (Long ttl : java.util.Arrays.asList(null, 0L, -1L)) {
            proxy.execute("ERP", "GIB", request());
            jdbc.update("UPDATE service_usage SET retention_interval_duration = ?", ttl);
            jdbc.update("UPDATE response_cache SET created_at = ?", utc(java.time.Instant.now().plusSeconds(60)));
            assertThat(cleanup.cleanupExpired()).isEqualTo(1);
            jdbc.update("UPDATE service_usage SET retention_interval_duration = 60");
        }
        proxy.execute("ERP", "GIB", request());
        jdbc.update("UPDATE response_cache SET created_at = NULL");
        assertThat(cleanup.cleanupExpired()).isEqualTo(1);
    }

    @Test void concurrentRefreshAndCleanupKeepTheFreshResponse() throws Exception {
        proxy.execute("ERP", "GIB", request());
        long usageId = jdbc.queryForObject("SELECT service_usage_id FROM response_cache", Long.class);
        jdbc.update("UPDATE response_cache SET created_at = ?", utc(java.time.Instant.now().minusSeconds(61)));
        var now = java.time.Instant.now();
        try (var executor = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            var refresh = executor.submit(() -> { start.await(); return proxy.execute("ERP", "GIB", request()); });
            var eviction = executor.submit(() -> { start.await(); return cleanupBatch.deleteBatch(usageId, now); });
            start.countDown();
            refresh.get(30, TimeUnit.SECONDS);
            eviction.get(30, TimeUnit.SECONDS);
        }
        assertThat(count("response_cache")).isEqualTo(1);
        assertThat(proxy.execute("ERP", "GIB", request()).cached()).isTrue();
        assertThat(calls.get()).isEqualTo(2);
    }

    @Test void clientsAndDifferentBodiesHaveSeparateResponses() {
        configurePatterns("vkn", 1, "vkn", null);
        echoBody = true;
        var first = proxy.execute("ERP", "GIB", request());
        var same = proxy.execute("CRM", "GIB", request());
        var otherRequest = new ProxyRequest(mapper.readTree("{\"vkn\":\"456\"}"));
        var different = proxy.execute("CRM", "GIB", otherRequest);
        assertThat(same.cached()).isFalse();
        assertThat(same.content()).isEqualTo(first.content());
        assertThat(different.cached()).isFalse();
        assertThat(different.content()).isNotEqualTo(first.content());
        var sharedOther = proxy.execute("ERP", "GIB", otherRequest);
        assertThat(sharedOther.cached()).isFalse();
        assertThat(sharedOther.content()).isEqualTo(different.content());
        assertThat(calls.get()).isEqualTo(4);
        assertThat(count("response_cache")).isEqualTo(4);
    }

    @Test void sameBodyOnDifferentServicesDoesNotShareCache() {
        String url = jdbc.queryForObject("SELECT url FROM external_service WHERE code='GIB'", String.class);
        jdbc.update("INSERT INTO external_service(code,url) VALUES ('MERSIS',?)", url);
        jdbc.update("INSERT INTO service_usage(client_system_id,external_service_id,retention_interval_duration) SELECT c.id,e.id,60 FROM client_system c CROSS JOIN external_service e WHERE e.code='MERSIS'");
        configurePatterns("vkn", 1, "result", null);
        assertThat(proxy.execute("ERP", "GIB", request()).cached()).isFalse();
        assertThat(proxy.execute("CRM", "MERSIS", request()).cached()).isFalse();
        assertThat(calls.get()).isEqualTo(2);
        assertThat(count("response_cache")).isEqualTo(2);
    }

    @Test void expiringOrCleaningOneClientDoesNotChangeAnotherClientCache() {
        proxy.execute("ERP", "GIB", request());
        jdbc.update("UPDATE response_cache SET created_at=?", utc(java.time.Instant.now().minusSeconds(61)));
        assertThat(proxy.execute("CRM", "GIB", request()).cached()).isFalse();
        assertThat(count("response_cache")).isEqualTo(2);
        jdbc.update("UPDATE service_usage SET retention_interval_duration=0 WHERE client_system_id=(SELECT id FROM client_system WHERE code='ERP')");
        assertThat(cleanup.cleanupExpired()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT c.code FROM response_cache r JOIN service_usage u ON u.id=r.service_usage_id JOIN client_system c ON c.id=u.client_system_id", String.class)).isEqualTo("CRM");
        assertThat(proxy.execute("CRM", "GIB", request()).cached()).isTrue();
        assertThat(calls.get()).isEqualTo(2);
    }

    @Test void clientScopedSearchNeverReturnsNewerOtherClientAndRejectsCrossClientLogLink() {
        String body="{\"vkn\":\"123\"}";
        proxy.execute("ERP","GIB",request());
        var erp=editor.find("ERP","GIB",body);
        responseBody="{\"result\":\"CRM response\"}";
        proxy.execute("CRM","GIB",request());
        var crm=editor.find("CRM","GIB",body);
        assertThat(erp.id()).isNotEqualTo(crm.id());
        assertThat(erp.serviceUsageId()).isNotEqualTo(crm.serviceUsageId());
        assertThat(editor.find("ERP","GIB",body).content()).isEqualTo(erp.content());
        assertThat(crm.clientCode()).isEqualTo("CRM");
        jdbc.update("UPDATE request_log SET response_cache_id=? WHERE client_system_code='ERP'",crm.id());
        assertThatThrownBy(()->editor.find("ERP","GIB",body)).isInstanceOfSatisfying(ProxyException.class,e->assertThat(e.getCode()).isEqualTo("CACHE_CLIENT_MISMATCH"));
    }
    @Test void differentClientTtlsAndRefreshesAreIndependent() {
        jdbc.update("UPDATE service_usage SET retention_interval_duration=5 WHERE client_system_id=(SELECT id FROM client_system WHERE code='ERP')");
        proxy.execute("ERP","GIB",request());
        proxy.execute("CRM","GIB",request());
        var crm=editor.find("CRM","GIB","{\"vkn\":\"123\"}");
        jdbc.update("UPDATE response_cache SET created_at=?",utc(java.time.Instant.now().minusSeconds(6)));
        responseBody="{\"result\":\"ERP refreshed\"}";
        assertThat(proxy.execute("ERP","GIB",request()).cached()).isFalse();
        assertThat(proxy.execute("CRM","GIB",request()).cached()).isTrue();
        assertThat(editor.get(crm.id()).content()).isEqualTo(crm.content());
        assertThat(calls.get()).isEqualTo(3);
        assertThat(count("response_cache")).isEqualTo(2);
    }
    @Test void approvalRejectsChangedClientUsageEvenWhenCacheVersionWasNotChanged() {
        proxy.execute("ERP","GIB",request());
        var cache=editor.find("ERP","GIB","{\"vkn\":\"123\"}");
        var preview=editor.preview(cache.id(),cache.version(),"{\"result\":\"edited\"}","Client binding test","editor");
        long crmUsage=jdbc.queryForObject("SELECT u.id FROM service_usage u JOIN client_system c ON c.id=u.client_system_id WHERE c.code='CRM'",Long.class);
        jdbc.update("UPDATE response_cache SET service_usage_id=? WHERE id=?",crmUsage,cache.id());
        assertThatThrownBy(()->changeRequests.submit(preview.id())).isInstanceOfSatisfying(ProxyException.class,e->assertThat(e.getCode()).isEqualTo("CHANGE_STALE"));
        assertThat(editor.get(cache.id()).content()).isEqualTo(cache.content());
    }
    @Test void fullRequestSearchUsesNewestGibLogWithinClientAcrossPages() {
        configurePatterns("kimlikNo + year", 1, "result", null);
        String first="{\"kimlikNo\":\"10000000001\",\"year\":2025}";
        String second="{\"kimlikNo\":10000000001,\"year\":2026}";
        proxy.execute("ERP","GIB",new ProxyRequest(mapper.readTree(first)));
        long firstCache=editor.find("ERP","GIB",first).id();
        proxy.execute("ERP","GIB",new ProxyRequest(mapper.readTree(second)));
        long secondCache=editor.find("ERP","GIB",second).id();
        assertThat(firstCache).isNotEqualTo(secondCache);
        var now=java.time.Instant.now();
        jdbc.update("UPDATE request_log SET query_date=? WHERE response_cache_id=?",utc(now.plusSeconds(10)),firstCache);
        jdbc.update("UPDATE request_log SET query_date=? WHERE response_cache_id=?",utc(now),secondCache);
        for (int i=0;i<101;i++)
            jdbc.update("INSERT INTO request_log(query_date,client_system_code,external_service_code,request_content) VALUES (?,'ERP',?,?)",
                utc(now.plusSeconds(30+i)),"GIB","{\"unrelated\":\"10000000001\",\"kimlikNo\":\"10000000002\"}");
        jdbc.update("INSERT INTO request_log(query_date,client_system_code,external_service_code,request_content) VALUES (?,'ERP',?,?)",
            utc(now.plusSeconds(200)),"MERSIS",first);
        jdbc.update("INSERT INTO request_log(query_date,client_system_code,external_service_code,request_content) VALUES (?,'ERP',?,?)",
            utc(now.plusSeconds(201)),"GIB","invalid JSON");
        assertThat(editor.find("ERP","GIB",first).id()).isEqualTo(firstCache);
        assertThat(editor.find("ERP","GIB",second).id()).isEqualTo(secondCache);
        assertThatThrownBy(() -> editor.find("ERP","GIB","{\"kimlikNo\":\"10000000001\"}"))
            .isInstanceOfSatisfying(ProxyException.class, e -> assertThat(e.getCode()).isEqualTo("REQUEST_LOG_NOT_FOUND"));
        jdbc.update("UPDATE request_log SET query_date=?,request_content=? WHERE response_cache_id=?",
            utc(now.plusSeconds(20)),first,secondCache);
        assertThat(editor.find("ERP","GIB",first).id()).isEqualTo(secondCache);
        assertThat(calls.get()).isEqualTo(2);
    }

    @Test void gibFullRequestSearchNeverFallsBackPastLatestUnlinkedLog() {
        configurePatterns("kimlikNo", 1, "result", null);
        String body="{\"kimlikNo\":\"10000000001\"}";
        proxy.execute("ERP","GIB",new ProxyRequest(mapper.readTree(body)));
        jdbc.update("INSERT INTO request_log(query_date,client_system_code,external_service_code,request_content) VALUES (?,'ERP',?,?)",
            utc(java.time.Instant.now().plusSeconds(30)),"GIB",body);
        assertThatThrownBy(() -> editor.find("ERP","GIB",body))
            .isInstanceOfSatisfying(ProxyException.class, e -> assertThat(e.getCode()).isEqualTo("CACHE_NOT_FOUND"));
        assertThatThrownBy(() -> editor.find("ERP","GIB","{\"kimlikNo\":\"10000000002\"}"))
            .isInstanceOfSatisfying(ProxyException.class, e -> assertThat(e.getCode()).isEqualTo("REQUEST_LOG_NOT_FOUND"));
    }

    @Test void agentFindUsesLatestQueryDateWithinClientRatherThanIdOrCurrentCacheKey() {
        var body=new ProxyRequest(mapper.readTree("{\"vkn\":\"1000000015\"}"));
        proxy.execute("ERP","GIB",body);
        long firstLog=jdbc.queryForObject("SELECT id FROM request_log",Long.class);
        long firstCache=jdbc.queryForObject("SELECT response_cache_id FROM request_log",Long.class);
        jdbc.update("UPDATE response_cache SET cache_key='historic-key' WHERE id=?", firstCache);
        proxy.execute("ERP","GIB",body);
        long secondLog=jdbc.queryForObject("SELECT MAX(id) FROM request_log",Long.class);
        long secondCache=jdbc.queryForObject("SELECT response_cache_id FROM request_log WHERE id=?",Long.class,secondLog);
        assertThat(secondCache).isNotEqualTo(firstCache);
        var now=java.time.Instant.now();
        jdbc.update("UPDATE request_log SET query_date=? WHERE id=?",utc(now.plusSeconds(10)),firstLog);
        jdbc.update("UPDATE request_log SET query_date=? WHERE id=?",utc(now),secondLog);
        // Unrelated newer rows must not hide the matching service/body.
        jdbc.update("INSERT INTO request_log(query_date,external_service_code,request_content) VALUES (?,?,?)",utc(now.plusSeconds(30)),"MERSIS","{\"vkn\":\"1000000015\"}");
        jdbc.update("INSERT INTO request_log(query_date,external_service_code,request_content) VALUES (?,?,?)",utc(now.plusSeconds(30)),"GIB","{\"vkn\":\"1000000016\"}");
        assertThat(editor.find("ERP","GIB","{\"vkn\":\"1000000015\"}").id()).isEqualTo(firstCache);
        // Equal query dates use descending id as a deterministic tie-breaker.
        jdbc.update("UPDATE request_log SET query_date=? WHERE id=?",utc(now.plusSeconds(10)),secondLog);
        assertThat(editor.find("ERP","GIB","{\"vkn\":\"1000000015\"}").id()).isEqualTo(secondCache);
        assertThat(calls.get()).isEqualTo(2);
    }
    @Test void agentFindDoesNotFallBackWhenLatestLogHasNoCacheOrNoLogExists() {
        var body=new ProxyRequest(mapper.readTree("{\"vkn\":\"1000000015\"}"));
        proxy.execute("ERP","GIB",body);
        jdbc.update("INSERT INTO request_log(query_date,client_system_code,external_service_code,request_content) VALUES (?,?,?,?)",
            utc(java.time.Instant.now().plusSeconds(30)),"ERP","GIB","{\"vkn\":\"1000000015\"}");
        assertThatThrownBy(()->editor.find("ERP","GIB","{\"vkn\":\"1000000015\"}"))
            .isInstanceOfSatisfying(ProxyException.class,e->assertThat(e.getCode()).isEqualTo("CACHE_NOT_FOUND"));
        jdbc.update("DELETE FROM request_log");
        assertThat(count("response_cache")).isEqualTo(1);
        assertThatThrownBy(()->editor.find("ERP","GIB","{\"vkn\":\"1000000015\"}"))
            .isInstanceOfSatisfying(ProxyException.class,e->assertThat(e.getCode()).isEqualTo("REQUEST_LOG_NOT_FOUND"));
        assertThat(calls.get()).isEqualTo(1);
    }
    @Test void patternKeysAndFullRequestLogSearchIgnoreObjectFormattingWithoutVkn() {
        configurePatterns("customer.id + customer.name + period", 1, "result", null);
        String body="{\"customer\":{\"id\":42,\"name\":\"Örnek\"},\"period\":2026,\"items\":[1,2]}";
        String reordered="{ \"items\": [1,2], \"period\":2026, \"customer\":{\"name\":\"Örnek\",\"id\":42} }";
        proxy.execute("ERP","GIB",new ProxyRequest(mapper.readTree(body)));
        assertThat(proxy.execute("ERP","GIB",new ProxyRequest(mapper.readTree(reordered))).cached()).isTrue();
        long firstCache=editor.find("ERP","GIB",reordered).id();
        String different=body.replace("2026","2025");
        assertThat(proxy.execute("ERP","GIB",new ProxyRequest(mapper.readTree(different))).cached()).isFalse();
        assertThat(editor.find("ERP","GIB",different).id()).isNotEqualTo(firstCache);
        // Existing formatted logs remain searchable even beyond the first database slice.
        jdbc.update("UPDATE request_log SET request_content=? WHERE response_cache_id=?",reordered,firstCache);
        for(int i=0;i<101;i++) jdbc.update("INSERT INTO request_log(query_date,client_system_code,external_service_code,request_content) VALUES (?,'ERP',?,?)",
            utc(java.time.Instant.now().plusSeconds(30)),"GIB",i==0?"{invalid":"{\"unrelated\":"+i+"}");
        assertThat(editor.find("ERP","GIB",body).id()).isEqualTo(firstCache);
        assertThatThrownBy(()->editor.find("ERP","GIB",body.replace("[1,2]","[2,1]")))
            .isInstanceOfSatisfying(ProxyException.class,e->assertThat(e.getCode()).isEqualTo("REQUEST_LOG_NOT_FOUND"));
        for(String invalid:java.util.List.of("", "null", "{", "{} {}"))
            assertThatThrownBy(()->editor.find("ERP","GIB",invalid))
                .isInstanceOfSatisfying(ProxyException.class,e->assertThat(e.getCode()).isEqualTo("INVALID_LOOKUP"));
        assertThat(calls.get()).isEqualTo(2);
    }
    @Test void commonPermissionsApplyToAllRegisteredServices() {
        jdbc.update("INSERT INTO external_service(code,url) SELECT 'MERSIS',url FROM external_service WHERE code='GIB'");
        jdbc.update("INSERT INTO external_service(code,url) SELECT 'NEW_SERVICE',url FROM external_service WHERE code='GIB'");
        jdbc.update("INSERT INTO service_usage(client_system_id,external_service_id,retention_interval_duration) SELECT c.id,e.id,60 FROM client_system c CROSS JOIN external_service e WHERE e.code<>'GIB'");
        configurePatterns("vkn", 1, "result", null);
        proxy.execute("ERP","GIB",request()); proxy.execute("ERP","MERSIS",request()); proxy.execute("ERP","NEW_SERVICE",request());
        TestAgentAuthentication.permissions("reader",CACHE_READ);
        assertThat(editor.serviceCodes()).containsExactly("GIB","MERSIS","NEW_SERVICE");
        for (String service : editor.serviceCodes()) {
            var value=editor.find("ERP",service,"{\"vkn\":\"123\"}");
            assertThat(value.serviceCode()).isEqualTo(service);
            assertThatThrownBy(() -> editor.preview(value.id(),value.version(),"{}","Test","reader")).isInstanceOf(AccessDeniedException.class);
        }
        TestAgentAuthentication.authorities("legacy-user","PERM_LEGACY_READ","PERM_PAGE_LEGACY_VIEW");
        assertThatThrownBy(editor::serviceCodes).isInstanceOf(AccessDeniedException.class);
    }
    @Test void inconsistentLogCannotReturnAnotherServiceAndDirectConfirmIsDisabled() {
        proxy.execute("ERP","GIB",request());
        jdbc.update("INSERT INTO external_service(code,url) SELECT 'MERSIS',url FROM external_service WHERE code='GIB'");
        jdbc.update("UPDATE request_log SET external_service_code='MERSIS'");
        assertThatThrownBy(() -> editor.find("ERP","MERSIS","{\"vkn\":\"123\"}"))
            .isInstanceOfSatisfying(ProxyException.class,e -> assertThat(e.getCode()).isEqualTo("CACHE_SERVICE_MISMATCH"));
        assertThatThrownBy(() -> editor.confirm("any","editor"))
            .isInstanceOfSatisfying(ProxyException.class,e -> assertThat(e.getCode()).isEqualTo("DIRECT_CONFIRM_DISABLED"));
    }
    @Test void submittedChangeNeedsAnotherUserAndPreservesClientTtlAndAudit() {
        proxy.execute("ERP","GIB",request());
        long id=jdbc.queryForObject("SELECT id FROM response_cache",Long.class);
        var before=editor.get(id);
        var preview=editor.preview(id,before.version(),"{\"result\":\"elle güncellendi\"}","Düzeltme","editor");
        var pending=changeRequests.submit(preview.id());
        assertThat(pending.request().status()).isEqualTo(com.example.cacher.agent.ChangeStatus.PENDING_APPROVAL);
        assertThat(changeRequests.submit(preview.id()).request().expiresAt()).isEqualTo(pending.request().expiresAt());
        assertThat(editor.get(id).content()).isEqualTo(before.content());
        assertThatThrownBy(() -> changeRequests.approve(preview.id(),pending.request().version(),null))
            .isInstanceOfSatisfying(ProxyException.class,e -> assertThat(e.getCode()).isEqualTo("SELF_REVIEW_FORBIDDEN"));
        assertThatThrownBy(() -> changeRequests.reject(preview.id(),pending.request().version(),"Red"))
            .isInstanceOfSatisfying(ProxyException.class,e -> assertThat(e.getCode()).isEqualTo("SELF_REVIEW_FORBIDDEN"));
        TestAgentAuthentication.permissions("checker",CACHE_READ,CACHE_UPDATE,CACHE_APPROVE);
        assertThatThrownBy(() -> changeRequests.reject(preview.id(),pending.request().version(),"Red")).isInstanceOf(AccessDeniedException.class);
        var approved=changeRequests.approve(preview.id(),pending.request().version(),"Uygun");
        assertThat(approved.reviewerSubject()).isEqualTo("checker");
        var after=editor.get(id);
        assertThat(after.content()).isEqualTo(preview.afterContent());
        assertThat(after.version()).isEqualTo(before.version()+1);
        assertThat(after.createdAt()).isEqualTo(before.createdAt());
        assertThat(after.ttlSeconds()).isEqualTo(before.ttlSeconds());
        assertThat(approved.request().clientCode()).isEqualTo("ERP");
        assertThat(approved.request().serviceUsageId()).isEqualTo(before.serviceUsageId());
        assertThat(proxy.execute("ERP","GIB",request()).content()).isEqualTo(preview.afterContent());
        assertThat(proxy.execute("CRM","GIB",request()).content()).isEqualTo(before.content());
        assertThat(calls.get()).isEqualTo(2);
        changeRequests.approve(preview.id(),pending.request().version(),"Retry");
        assertThat(editor.get(id).version()).isEqualTo(after.version());
        TestAgentAuthentication.permissions("checker",CACHE_READ,CACHE_UPDATE);
        assertThatThrownBy(() -> changeRequests.approve(preview.id(),pending.request().version(),null)).isInstanceOf(AccessDeniedException.class);
        assertThat(jdbc.queryForObject("SELECT actor FROM cache_change",String.class)).isEqualTo("editor");
        assertThat(jdbc.queryForObject("SELECT before_content FROM cache_change",String.class)).isEqualTo(before.content());
    }
    @Test void ownerIsolationIsExactBeforePaginationAndDraftsArePrivate() {
        proxy.execute("ERP","GIB",request());
        long id=jdbc.queryForObject("SELECT id FROM response_cache",Long.class);
        var preview=editor.preview(id,0,"{}","Test","editor");
        for (String other : java.util.List.of("EDITOR","editor ","bob")) {
            TestAgentAuthentication.all(other);
            assertThat(changeRequests.list(com.example.cacher.agent.ChangeRequestService.View.MINE,null,0,1).totalElements()).isZero();
            assertThatThrownBy(() -> changeRequests.submit(preview.id())).hasMessageContaining("bulunamadı");
            assertThatThrownBy(() -> changeRequests.get(preview.id())).hasMessageContaining("bulunamadı");
        }
        var authorities=java.util.Arrays.stream(com.example.cacher.agent.security.AgentPermission.values()).map(com.example.cacher.agent.security.AgentPermission::authority).toArray(String[]::new);
        for(String issuer:java.util.List.of("local-basic",TestAgentAuthentication.ISSUER.toUpperCase(java.util.Locale.ROOT),TestAgentAuthentication.ISSUER+" ")) {
            TestAgentAuthentication.issuerAuthorities(issuer,"editor",authorities);
            assertThat(changeRequests.list(com.example.cacher.agent.ChangeRequestService.View.MINE,null,0,1).totalElements()).isZero();
            assertThatThrownBy(() -> changeRequests.submit(preview.id())).hasMessageContaining("bulunamadı");
        }
        TestAgentAuthentication.all("editor");
        changeRequests.submit(preview.id());
        assertThat(changeRequests.list(com.example.cacher.agent.ChangeRequestService.View.REVIEW,null,0,1).totalElements()).isZero();
        TestAgentAuthentication.permissions("other-maker",CACHE_READ,CACHE_UPDATE);
        assertThatThrownBy(() -> changeRequests.get(preview.id())).hasMessageContaining("bulunamadı");
        assertThatThrownBy(() -> changeRequests.list(com.example.cacher.agent.ChangeRequestService.View.REVIEW,null,0,1)).isInstanceOf(AccessDeniedException.class);
        TestAgentAuthentication.all("checker");
        assertThat(changeRequests.list(com.example.cacher.agent.ChangeRequestService.View.REVIEW,com.example.cacher.agent.ChangeStatus.PENDING_APPROVAL,0,1).totalElements()).isEqualTo(1);
        assertThat(changeRequests.get(preview.id()).canApprove()).isTrue();
    }
    @Test void rejectionAndRepeatedRejectionNeverWriteCache() {
        proxy.execute("ERP","GIB",request()); long id=jdbc.queryForObject("SELECT id FROM response_cache",Long.class);
        var before=editor.get(id); var preview=editor.preview(id,0,"{}","Test","editor");
        var pending=changeRequests.submit(preview.id());
        TestAgentAuthentication.permissions("checker",CACHE_READ,CACHE_UPDATE,CACHE_REJECT);
        assertThatThrownBy(() -> changeRequests.approve(preview.id(),pending.request().version(),null)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> changeRequests.reject(preview.id(),pending.request().version()," ")).hasMessageContaining("red gerekçesi");
        var result=changeRequests.reject(preview.id(),pending.request().version(),"Bilgi eksik");
        assertThat(result.request().status()).isEqualTo(com.example.cacher.agent.ChangeStatus.REJECTED);
        assertThat(changeRequests.reject(preview.id(),pending.request().version(),"Retry").reviewComment()).isEqualTo("Bilgi eksik");
        assertThat(editor.get(id)).isEqualTo(before);
        TestAgentAuthentication.all("another-checker");
        assertThatThrownBy(() -> changeRequests.approve(preview.id(),result.request().version(),null)).hasMessageContaining("uygun durumda değil");
    }
    @Test void pendingExpiryAndDecisionVersionAreEnforced() {
        proxy.execute("ERP","GIB",request());
        long id=jdbc.queryForObject("SELECT id FROM response_cache",Long.class);
        var before=editor.get(id);
        var preview=editor.preview(id,0,"{}","Test","editor");
        var pending=changeRequests.submit(preview.id());
        TestAgentAuthentication.all("checker");
        assertThatThrownBy(() -> changeRequests.approve(preview.id(),pending.request().version()+1,null))
            .isInstanceOfSatisfying(ProxyException.class,e -> assertThat(e.getCode()).isEqualTo("CHANGE_VERSION_CONFLICT"));
        jdbc.update("UPDATE cache_change SET expires_at=DATEADD(DAY,-1,CURRENT_TIMESTAMP) WHERE id=?",preview.id());
        assertThat(changeRequests.list(com.example.cacher.agent.ChangeRequestService.View.REVIEW,com.example.cacher.agent.ChangeStatus.PENDING_APPROVAL,0,20).totalElements()).isZero();
        assertThat(changeRequests.list(com.example.cacher.agent.ChangeRequestService.View.REVIEW,com.example.cacher.agent.ChangeStatus.EXPIRED,0,20).totalElements()).isEqualTo(1);
        assertThatThrownBy(() -> changeRequests.approve(preview.id(),pending.request().version(),null))
            .isInstanceOfSatisfying(ProxyException.class,e -> assertThat(e.getCode()).isEqualTo("CHANGE_EXPIRED"));
        assertThat(jdbc.queryForObject("SELECT status FROM cache_change WHERE id=?",String.class,preview.id())).isEqualTo("EXPIRED");
        assertThat(editor.get(id)).isEqualTo(before);
    }
    @Test void concurrentDecisionsApplyExactlyOnce() throws Exception {
        proxy.execute("ERP","GIB",request()); long id=jdbc.queryForObject("SELECT id FROM response_cache",Long.class);
        var preview=editor.preview(id,0,"{}","Test","editor"); var pending=changeRequests.submit(preview.id());
        var start=new CountDownLatch(1);
        try(var executor=Executors.newFixedThreadPool(2)) {
            var futures=new java.util.ArrayList<Future<Boolean>>();
            for(String name:java.util.List.of("checker1","checker2")) futures.add(executor.submit(() -> {
                TestAgentAuthentication.all(name);
                try { start.await(); changeRequests.approve(preview.id(),pending.request().version(),null); return true; }
                catch(ProxyException e) { assertThat(e.getCode()).isEqualTo("CHANGE_NOT_PENDING"); return false; }
                finally { TestAgentAuthentication.clear(); }
            }));
            start.countDown(); int succeeded=0; for(var f:futures) if(f.get(15,TimeUnit.SECONDS)) succeeded++;
            assertThat(succeeded).isEqualTo(1);
        }
        assertThat(editor.get(id).version()).isEqualTo(1);
    }
    @Test void approvalFiltersAndAllSortColumnsApplyBeforePagination() {
        jdbc.update("UPDATE service_usage SET retention_interval_duration=3600");
        jdbc.update("UPDATE external_service SET name='Vergi Hizmeti'");
        proxy.execute("ERP","GIB",request()); long id=jdbc.queryForObject("SELECT id FROM response_cache",Long.class);
        var ids=new java.util.ArrayList<String>();
        for (int n=0;n<27;n++) {
            var draft=editor.preview(id,0,"{}","Reason "+String.format("%02d",n),"editor");
            changeRequests.submit(draft.id()); ids.add(draft.id());
            jdbc.update("UPDATE cache_change SET submitted_at=?,actor_name=?,service_name=? WHERE id=?",
                    utc(java.time.Instant.parse("2026-01-01T00:00:00Z").plusSeconds(n)),
                    String.format("Maker %02d",n),String.format("Service %02d",n),draft.id());
        }
        var view=com.example.cacher.agent.ChangeRequestService.View.REVIEW;
        var asc=org.springframework.data.domain.Sort.Direction.ASC;
        var desc=org.springframework.data.domain.Sort.Direction.DESC;
        var time=com.example.cacher.agent.CacheChangeSearch.SortField.requestedAt;
        TestAgentAuthentication.all("checker");
        var first=changeRequests.list(view,null,0,25,null,null,null,time,asc);
        var second=changeRequests.list(view,null,1,25,null,null,null,time,asc);
        assertThat(first.totalElements()).isEqualTo(27); assertThat(first.totalPages()).isEqualTo(2);
        assertThat(first.items()).hasSize(25); assertThat(second.items()).hasSize(2);
        assertThat(first.items()).extracting(com.example.cacher.agent.ChangeRequestService.Summary::id).containsExactlyElementsOf(ids.subList(0,25));
        assertThat(second.items()).extracting(com.example.cacher.agent.ChangeRequestService.Summary::id).containsExactlyElementsOf(ids.subList(25,27));
        var filtered=changeRequests.list(view,com.example.cacher.agent.ChangeStatus.PENDING_APPROVAL,0,25,ids.get(26),"maker 26","service 26",time,desc);
        assertThat(filtered.items()).extracting(com.example.cacher.agent.ChangeRequestService.Summary::id).containsExactly(ids.get(26));
        assertThat(filtered.totalElements()).isEqualTo(1);
        for (String service:java.util.List.of("gib","GIB","GİB"))
            assertThat(changeRequests.list(view,null,0,25,null,null,service,time,desc).totalElements()).isEqualTo(27);
        for (String literal:java.util.List.of("Maker %","Maker _","Maker [","Maker !"))
            assertThat(changeRequests.list(view,null,0,25,null,literal,null,time,desc).totalElements()).isZero();
        // Effective EXPIRED status must sort and filter as EXPIRED before it is persisted.
        jdbc.update("UPDATE cache_change SET expires_at=? WHERE id=?",utc(java.time.Instant.now().minusSeconds(1)),ids.get(0));
        assertThat(changeRequests.list(view,com.example.cacher.agent.ChangeStatus.EXPIRED,0,25,null,null,null,time,desc).totalElements()).isEqualTo(1);
        for (var column:com.example.cacher.agent.CacheChangeSearch.SortField.values()) {
            var forward=changeRequests.list(view,null,0,100,null,null,null,column,asc).items();
            var backward=changeRequests.list(view,null,0,100,null,null,null,column,desc).items();
            assertThat(backward).extracting(com.example.cacher.agent.ChangeRequestService.Summary::id)
                    .containsExactlyElementsOf(forward.reversed().stream().map(com.example.cacher.agent.ChangeRequestService.Summary::id).toList());
        }
        TestAgentAuthentication.all("unrelated-maker");
        assertThat(changeRequests.list(com.example.cacher.agent.ChangeRequestService.View.MINE,null,0,25,null,"Maker",null,time,asc).totalElements()).isZero();
    }
    @Test void approvalDatesIncludeBothCalendarDaysInIstanbulBeforePagination() {
        proxy.execute("ERP","GIB",request()); long id=jdbc.queryForObject("SELECT id FROM response_cache",Long.class);
        var start=java.time.Instant.parse("2026-10-26T21:00:00Z");
        var end=start.plusSeconds(86400);
        var ids=new java.util.ArrayList<String>();
        for (var instant:java.util.List.of(start.minusSeconds(1),start,end.minusNanos(1000),end)) {
            var draft=editor.preview(id,0,"{}","Tarih testi","editor"); changeRequests.submit(draft.id()); ids.add(draft.id());
            jdbc.update("UPDATE cache_change SET submitted_at=? WHERE id=?",utc(instant),draft.id());
        }
        var draft=editor.preview(id,0,"{}","Taslak tarihi","editor");
        jdbc.update("UPDATE cache_change SET created_at=? WHERE id=?",utc(start.plusSeconds(10)),draft.id());
        var day=java.time.LocalDate.of(2026,10,27);
        var view=com.example.cacher.agent.ChangeRequestService.View.REVIEW;
        var time=com.example.cacher.agent.CacheChangeSearch.SortField.requestedAt;
        var asc=org.springframework.data.domain.Sort.Direction.ASC;
        TestAgentAuthentication.all("checker");
        var first=changeRequests.list(view,null,0,1,null,null,null,time,asc,day,day);
        assertThat(first.totalElements()).isEqualTo(2); assertThat(first.totalPages()).isEqualTo(2);
        assertThat(first.items()).extracting(com.example.cacher.agent.ChangeRequestService.Summary::id).containsExactly(ids.get(1));
        assertThat(changeRequests.list(view,null,1,1,null,null,null,time,asc,day,day).items())
            .extracting(com.example.cacher.agent.ChangeRequestService.Summary::id).containsExactly(ids.get(2));
        assertThat(changeRequests.list(view,null,0,25,null,null,null,time,asc,day,null).totalElements()).isEqualTo(3);
        assertThat(changeRequests.list(view,null,0,25,null,null,null,time,asc,null,day).totalElements()).isEqualTo(3);
        assertThat(changeRequests.list(view,null,0,25,null,null,null,time,asc,null,null).totalElements()).isEqualTo(4);
        assertThatThrownBy(() -> changeRequests.list(view,null,0,25,null,null,null,time,asc,day.plusDays(1),day))
            .isInstanceOfSatisfying(ProxyException.class,e -> assertThat(e.getCode()).isEqualTo("INVALID_DATE_RANGE"));
        TestAgentAuthentication.all("editor");
        assertThat(changeRequests.list(com.example.cacher.agent.ChangeRequestService.View.MINE,null,0,25,null,null,null,time,asc,day,day).totalElements()).isEqualTo(3);
    }
    @Test void submitCapturesKeycloakUsernameInsteadOfAnOldDraftName() {
        proxy.execute("ERP","GIB",request()); long id=jdbc.queryForObject("SELECT id FROM response_cache",Long.class);
        var draft=editor.preview(id,0,"{}","Test","editor");
        jdbc.update("UPDATE cache_change SET actor_name='Old Full Name' WHERE id=?",draft.id());
        var context=org.springframework.security.core.context.SecurityContextHolder.getContext();
        var original=(org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken)context.getAuthentication();
        var jwt=org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test")
            .headers(values -> values.putAll(original.getToken().getHeaders()))
            .claims(values -> values.putAll(original.getToken().getClaims()))
            .claim("preferred_username","maker").claim("name","Full Name").build();
        context.setAuthentication(new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt,original.getAuthorities()));
        var submitted=changeRequests.submit(draft.id());
        assertThat(submitted.request().actorName()).isEqualTo("maker");
        assertThat(submitted.request().actor()).isEqualTo("editor");
        assertThat(jdbc.queryForObject("SELECT actor_name FROM cache_change WHERE id=?",String.class,draft.id())).isEqualTo("maker");
        TestAgentAuthentication.all("editor");
        assertThat(changeRequests.submit(draft.id()).request().actorName()).isEqualTo("maker");
    }
    @Test void decisionUsernameIsPersistedForApprovalAndRejectionAndPreservedOnReplay() {
        String reviewer="a3a24d10-75c0-4244-96be-3469ce73a177";
        for(boolean approve:java.util.List.of(true,false)) {
            TestAgentAuthentication.all("maker");
            var submitted=definitionChanges.submit(com.example.cacher.agent.OperationType.CLIENT_DEFINITION,
                com.example.cacher.agent.DefinitionChangeService.Action.CREATE,null,null,
                new com.example.cacher.dto.ClientSystemDtos.Input("REVIEW_NAME_"+approve,"Review name",null),java.util.UUID.randomUUID());
            TestAgentAuthentication.withUsername(reviewer,"  onayci  ");
            var decided=approve?changeRequests.approve(submitted.requestId(),0,"Uygun"):changeRequests.reject(submitted.requestId(),0,"Eksik bilgi");
            assertThat(decided.reviewerUsername()).isEqualTo("onayci");
            assertThat(decided.reviewerSubject()).isEqualTo(reviewer);
            assertThat(jdbc.queryForObject("SELECT reviewer_username FROM cache_change WHERE id=?",String.class,submitted.requestId())).isEqualTo("onayci");
            TestAgentAuthentication.withUsername(reviewer,"renamed-checker");
            var replay=approve?changeRequests.approve(submitted.requestId(),0,"Retry"):changeRequests.reject(submitted.requestId(),0,"Retry");
            assertThat(replay.reviewerUsername()).isEqualTo("onayci");
            assertThat(replay.request().version()).isEqualTo(decided.request().version());
            TestAgentAuthentication.all("maker");
            assertThat(changeRequests.get(submitted.requestId()).reviewerUsername()).isEqualTo("onayci");
        }
    }
    @Test void missingDecisionUsernameNeverFallsBackToSubjectOrFullName() {
        TestAgentAuthentication.all("maker");
        var submitted=definitionChanges.submit(com.example.cacher.agent.OperationType.CLIENT_DEFINITION,
            com.example.cacher.agent.DefinitionChangeService.Action.CREATE,null,null,
            new com.example.cacher.dto.ClientSystemDtos.Input("REVIEW_NO_NAME","No username",null),java.util.UUID.randomUUID());
        TestAgentAuthentication.withUsername("checker-subject",null);
        var decided=changeRequests.approve(submitted.requestId(),0,null);
        assertThat(decided.reviewerSubject()).isEqualTo("checker-subject");
        assertThat(decided.reviewerUsername()).isNull();
        assertThat(jdbc.queryForObject("SELECT reviewer_username FROM cache_change WHERE id=?",String.class,submitted.requestId())).isNull();
    }
    @Test void approvalDisplayNamesAreSnapshotsAndDoNotReplaceIdentity() {
        jdbc.update("UPDATE external_service SET name=?","Vergi Hizmeti");
        proxy.execute("ERP","GIB",request()); long id=jdbc.queryForObject("SELECT id FROM response_cache",Long.class);
        var draft=editor.preview(id,0,"{}","Test","editor");
        var pending=changeRequests.submit(draft.id());
        assertThat(pending.request().actor()).isEqualTo("editor");
        assertThat(pending.request().actorName()).isEqualTo("Shared Display Name");
        assertThat(pending.request().serviceName()).isEqualTo("Vergi Hizmeti");
        jdbc.update("UPDATE external_service SET name='Renamed service'");
        jdbc.update("UPDATE response_cache SET created_at=?",utc(java.time.Instant.now().minusSeconds(120)));
        cleanup.cleanupExpired();
        assertThat(count("response_cache")).isZero();
        var historic=changeRequests.get(draft.id()).request();
        assertThat(historic.actorName()).isEqualTo("Shared Display Name");
        assertThat(historic.serviceName()).isEqualTo("Vergi Hizmeti");
    }
    @Test void expiredCacheIsReadableButCannotBePreviewedOrSubmitted() {
        proxy.execute("ERP","GIB",request());
        long id=jdbc.queryForObject("SELECT id FROM response_cache",Long.class);
        var before=editor.get(id);
        assertThat(before.expired()).isFalse();
        var draft=editor.preview(id,0,"{}","Test","editor");
        jdbc.update("UPDATE response_cache SET created_at=?",utc(java.time.Instant.now().minusSeconds(120)));
        var expired=editor.get(id);
        assertThat(expired.expired()).isTrue();
        assertThat(editor.find("ERP","GIB","{\"vkn\":\"123\"}").expired()).isTrue();
        assertThat(expired.content()).isEqualTo(before.content());
        assertThatThrownBy(() -> editor.preview(id,0,"{}","Test","editor"))
            .isInstanceOfSatisfying(ProxyException.class,e -> assertThat(e.getCode()).isEqualTo("CACHE_EXPIRED"));
        assertThat(count("cache_change")).isEqualTo(1);
        assertThatThrownBy(() -> changeRequests.submit(draft.id()))
            .isInstanceOfSatisfying(ProxyException.class,e -> assertThat(e.getCode()).isEqualTo("CACHE_EXPIRED"));
        assertThat(changeRequests.get(draft.id()).request().status()).isEqualTo(com.example.cacher.agent.ChangeStatus.STALE);
        var after=editor.get(id);
        assertThat(after.content()).isEqualTo(before.content());
        assertThat(after.version()).isEqualTo(before.version());
        assertThat(after.createdAt()).isEqualTo(expired.createdAt());
        assertThat(calls.get()).isEqualTo(1);
        // A normal proxy call refreshes the expired entry; administrative reads never do.
        proxy.execute("ERP","GIB",request());
        assertThat(editor.get(id).expired()).isFalse();
        assertThat(calls.get()).isEqualTo(2);
    }
    @Test void staleRequestsCannotOverwriteChangedOrExpiredCache() {
        proxy.execute("ERP","GIB",request()); long id=jdbc.queryForObject("SELECT id FROM response_cache",Long.class);
        var a=editor.preview(id,0,"{\"a\":1}","A","editor"); var pa=changeRequests.submit(a.id());
        var b=editor.preview(id,0,"{\"b\":2}","B","editor"); var pb=changeRequests.submit(b.id());
        TestAgentAuthentication.all("checker"); changeRequests.approve(a.id(),pa.request().version(),null);
        assertThatThrownBy(() -> changeRequests.approve(b.id(),pb.request().version(),null))
            .isInstanceOfSatisfying(ProxyException.class,e -> assertThat(e.getCode()).isEqualTo("CHANGE_STALE"));
        assertThat(changeRequests.get(b.id()).request().status()).isEqualTo(com.example.cacher.agent.ChangeStatus.STALE);
        assertThat(editor.get(id).content()).isEqualTo(a.afterContent());
        var c=editor.preview(id,1,"{}","C","checker"); var pc=changeRequests.submit(c.id());
        jdbc.update("UPDATE response_cache SET created_at=?",utc(java.time.Instant.now().minusSeconds(120)));
        TestAgentAuthentication.all("checker2");
        assertThatThrownBy(() -> changeRequests.approve(c.id(),pc.request().version(),null))
            .hasMessageContaining("geçerlilik süresi")
            .isInstanceOfSatisfying(ProxyException.class,e -> assertThat(e.getCode()).isEqualTo("CACHE_EXPIRED"));
        assertThat(editor.get(id).version()).isEqualTo(1);
        assertThat(changeRequests.get(c.id()).request().status()).isEqualTo(com.example.cacher.agent.ChangeStatus.STALE);
    }
    @Test void expiryStatusAndFilterAgreeAndNoCacheIsRecreated() {
        proxy.execute("ERP","GIB",request()); long id=jdbc.queryForObject("SELECT id FROM response_cache",Long.class);
        for(String invalid:java.util.List.of("{","null","{} {}")) assertThatThrownBy(() -> editor.preview(id,0,invalid,"Test","editor")).hasMessageContaining("geçerli bir JSON");
        var preview=editor.preview(id,0,"{}","Test","editor");
        jdbc.update("UPDATE cache_change SET expires_at=?",utc(java.time.Instant.now().minusSeconds(1)));
        assertThat(changeRequests.list(com.example.cacher.agent.ChangeRequestService.View.MINE,com.example.cacher.agent.ChangeStatus.EXPIRED,0,20).totalElements()).isEqualTo(1);
        assertThatThrownBy(() -> changeRequests.submit(preview.id())).hasMessageContaining("süresi doldu");
        assertThat(jdbc.queryForObject("SELECT status FROM cache_change WHERE id=?",String.class,preview.id())).isEqualTo("EXPIRED");
        var next=editor.preview(id,0,"{}","Test","editor"); var pending=changeRequests.submit(next.id());
        jdbc.update("UPDATE response_cache SET created_at=?",utc(java.time.Instant.now().minusSeconds(120))); cleanup.cleanupExpired();
        TestAgentAuthentication.all("checker");
        assertThatThrownBy(() -> changeRequests.approve(next.id(),pending.request().version(),null)).hasMessageContaining("silindi");
        assertThat(count("response_cache")).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM cache_change WHERE id=?",String.class,next.id())).isEqualTo("STALE");
    }

}
