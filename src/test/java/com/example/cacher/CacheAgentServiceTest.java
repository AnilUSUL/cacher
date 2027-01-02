package com.example.cacher;

import com.example.cacher.agent.*;
import com.example.cacher.agent.security.AgentAuthorization;
import com.example.cacher.agent.conversation.ConversationDomain;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class CacheAgentServiceTest {
    final JsonMapper mapper=new JsonMapper();
    final AgentModel model=mock(AgentModel.class);
    final CacheEditorService editor=mock(CacheEditorService.class);
    final CacheAgentService agent=new CacheAgentService(model,editor,mapper,new AgentAuthorization());
    @org.junit.jupiter.api.BeforeEach void authenticate() { TestAgentAuthentication.all("editor"); }
    @org.junit.jupiter.api.AfterEach void clearAuthentication() { TestAgentAuthentication.clear(); }
    @Test void findsCacheWithToolsWithoutSendingResponseContentToModel() {
        var view=new CacheEditorService.CacheView(1,2,"GIB","SECRET_RESPONSE","application/json",java.time.Instant.now(),60L,false,"ERP",11L);
        when(editor.find("ERP","GIB","{\"vkn\":\"1000000015\",\"year\":2026}")).thenReturn(view);
        var response=mapper.createObjectNode();
        response.putArray("output").addObject().put("type","function_call").put("name","find_cache")
            .put("call_id","c1").put("arguments",mapper.createObjectNode().put("clientCode","ERP").put("serviceCode","GIB").put("requestContent","{\"vkn\":\"1000000015\",\"year\":2026}").toString());
        when(model.respond(any(),any())).thenReturn(response,
            mapper.readTree("{\"output\":[{\"type\":\"message\",\"content\":[{\"type\":\"output_text\",\"text\":\"Kayıt bulundu.\"}]}]}"));
        var history=mapper.createArrayNode();
        var reply=agent.chat(history,"GIB servisinde request içeriği {\"vkn\":\"1000000015\",\"year\":2026} olan kaydı bul", ConversationDomain.CACHE);
        assertThat(reply.records()).containsExactly(view);
        assertThat(mapper.valueToTree(reply).propertyNames()).containsExactlyInAnyOrder("message", "records", "recordActions");
        assertThat(history.toString()).contains("function_call_output").doesNotContain("SECRET_RESPONSE");
        var toolResult = mapper.readTree(history.get(2).path("output").asText());
        assertThat(toolResult.path("canUpdate").asBoolean()).isTrue();
        assertThat(toolResult.path("nextStep").asText()).isEqualTo("Düzenle");
        verify(editor,never()).confirm(anyString(),anyString());
    }
    @Test void cacheLookupReturnsTheSameContractForAllServices() {
        for (String service : java.util.List.of("GIB", "MERSIS")) {
            var view=new CacheEditorService.CacheView(7,2,service,"SECRET_RESPONSE","application/json",java.time.Instant.now(),60L,false,"ERP",11L);
            when(editor.find(anyString(),anyString(),anyString())).thenReturn(view);
            var args=mapper.createObjectNode()
                .put("clientCode","ERP").put("serviceCode",service).put("requestContent","{}");
            var response=mapper.createObjectNode();
            response.putArray("output").addObject().put("type","function_call").put("name","find_cache")
                .put("call_id","draft1").put("arguments",args.toString());
            when(model.respond(any(),any())).thenReturn(response,mapper.readTree("{\"output\":[]}"));
            var history=mapper.createArrayNode();
            var reply=agent.chat(history,"Cache kaydını güncelle", ConversationDomain.CACHE);
            assertThat(history.toString()).doesNotContain("SECRET_RESPONSE");
        }
        verify(editor,never()).confirm(anyString(),anyString());
    }

    @Test void servicesAndToolsAreSharedAcrossConversationDomains() {
        when(editor.serviceCodes()).thenReturn(java.util.List.of("GIB","MERSIS","NEW_SERVICE"));
        for(var domain:ConversationDomain.values()) {
            var count=new java.util.concurrent.atomic.AtomicInteger();
            doAnswer(invocation -> {
                var tools=invocation.getArgument(1,tools.jackson.databind.node.ArrayNode.class);
                assertThat(tools).extracting(tool -> tool.path("name").asText())
                    .containsExactly("list_services", "find_cache");
                assertThat(tools.get(1).path("parameters").path("properties").path("serviceCode").has("enum")).isFalse();
                assertThat(tools.get(1).path("parameters").path("required"))
                    .extracting(field -> field.asText()).contains("serviceCode", "requestContent");
                assertThat(tools.get(1).path("parameters").path("properties").propertyNames()).containsExactlyInAnyOrderElementsOf(
                    domain == ConversationDomain.OPERATIONS ? java.util.List.of("clientCode", "serviceCode", "requestContent", "operation") : java.util.List.of("clientCode", "serviceCode", "requestContent"));
                return count.getAndIncrement()==0 ? mapper.readTree("""
                    {"output":[{"type":"function_call","name":"list_services","call_id":"list","arguments":"{}"}]}
                    """) : mapper.readTree("{\"output\":[]}");
            }).when(model).respond(any(),any());
            var history=mapper.createArrayNode(); agent.chat(history,"Listele",domain);
            assertThat(history.get(2).path("output").asText()).contains("GIB","MERSIS","NEW_SERVICE");
        }
    }

    @Test void readOnlyUserReceivesRecordWithoutUpdatePermission() {
        TestAgentAuthentication.permissions("editor",
                com.example.cacher.agent.security.AgentPermission.CACHE_READ);
        var view=new CacheEditorService.CacheView(7,2,"GIB","SECRET_RESPONSE","application/json",java.time.Instant.now(),60L,false,"ERP",11L);
        String request="{\"kimlikNo\":\"10000000001\",\"kimlikTipi\":6}";
        when(editor.find("ERP","GIB",request)).thenReturn(view);
        var args=mapper.createObjectNode().put("clientCode","ERP").put("serviceCode","GIB").put("requestContent",request);
        var response=mapper.createObjectNode();
        response.putArray("output").addObject().put("type","function_call").put("name","find_cache")
                .put("call_id","readonly").put("arguments",args.toString());
        when(model.respond(any(),any())).thenReturn(response,mapper.readTree("{\"output\":[]}"));
        var history=mapper.createArrayNode();
        var reply=agent.chat(history,"Cache güncelleme",ConversationDomain.CACHE);
        assertThat(reply.records()).containsExactly(view);
        var toolResult = mapper.readTree(history.get(2).path("output").asText());
        assertThat(toolResult.path("canUpdate").asBoolean()).isFalse();
        assertThat(toolResult.path("nextStep").asText()).isEqualTo("Görüntüle");
    }

    @Test void unifiedConversationCanReadGibAndUpdateMersisInTheSameTurn() {
        var gib = new CacheEditorService.CacheView(7,2,"GIB","PRIVATE_GIB","application/json",java.time.Instant.now(),60L,false,"ERP",11L);
        var mersis = new CacheEditorService.CacheView(8,1,"MERSIS","PRIVATE_MERSIS","application/json",java.time.Instant.now(),60L,false,"ERP",11L);
        String request="{\"kimlikNo\":\"10000000001\",\"kimlikTipi\":6}";
        when(editor.find("ERP","GIB",request)).thenReturn(gib);
        when(editor.find("ERP","MERSIS","{}")).thenReturn(mersis);
        var response=mapper.createObjectNode();
        var calls=response.putArray("output");
        calls.addObject().put("type","function_call").put("name","find_cache").put("call_id","gib")
            .put("arguments",mapper.createObjectNode().put("clientCode","ERP").put("serviceCode","GIB").put("requestContent",request).put("operation","VIEW").toString());
        calls.addObject().put("type","function_call").put("name","find_cache").put("call_id","mersis")
            .put("arguments",mapper.createObjectNode().put("clientCode","ERP").put("serviceCode","MERSIS").put("requestContent","{}").put("operation","UPDATE").toString());
        when(model.respond(any(),any())).thenReturn(response,mapper.readTree("{\"output\":[]}"));
        var history=mapper.createArrayNode();
        var result=agent.chat(history,"GIB görüntüle ve MERSIS güncelle",ConversationDomain.OPERATIONS);
        assertThat(result.records()).containsExactly(gib,mersis);
        assertThat(result.recordActions()).containsEntry(7L,"VIEW").containsEntry(8L,"UPDATE");
        assertThat(history.toString()).doesNotContain("PRIVATE_GIB","PRIVATE_MERSIS");
        verify(editor,never()).confirm(anyString(),anyString());
    }

    @Test void unifiedToolsRejectUnauthorizedUpdatesBeforeDatabaseLookup() {
        TestAgentAuthentication.permissions("editor",com.example.cacher.agent.security.AgentPermission.CACHE_READ);
        var response=mapper.createObjectNode();
        response.putArray("output").addObject().put("type","function_call").put("name","find_cache").put("call_id","denied")
            .put("arguments",mapper.createObjectNode().put("clientCode","ERP").put("serviceCode","GIB").put("requestContent","{}").put("operation","UPDATE").toString());
        when(model.respond(any(),any())).thenReturn(response,mapper.readTree("{\"output\":[]}"));
        var history=mapper.createArrayNode();
        var result=agent.chat(history,"Cache güncelle",ConversationDomain.OPERATIONS);
        assertThat(result.records()).isEmpty();
        assertThat(result.recordActions()).isEmpty();
        assertThat(history.get(2).path("output").asText()).contains("FORBIDDEN");
        verifyNoInteractions(editor);
    }

    @Test void unifiedServiceListAndSchemasExposeOnlyAuthorizedOperations() {
        TestAgentAuthentication.permissions("reader",
            com.example.cacher.agent.security.AgentPermission.CACHE_READ);
        when(editor.serviceCodes()).thenReturn(java.util.List.of("GIB","MERSIS","UNKNOWN"));
        var list=mapper.readTree("""
            {"output":[{"type":"function_call","name":"list_services","call_id":"list","arguments":"{}"}]}
            """);
        var count=new java.util.concurrent.atomic.AtomicInteger();
        when(model.respond(any(),any())).thenAnswer(invocation -> {
            var tools=invocation.getArgument(1,tools.jackson.databind.node.ArrayNode.class);
            assertThat(tools).extracting(tool -> tool.path("name").asText())
                .containsExactly("list_services", "find_cache");
            var props=tools.get(1).path("parameters").path("properties");
            assertThat(props.path("serviceCode").has("enum")).isFalse();
            assertThat(props.path("operation").path("enum").toString()).isEqualTo("[\"VIEW\"]");
            return count.getAndIncrement()==0 ? list : mapper.readTree("{\"output\":[]}");
        });
        var history=mapper.createArrayNode();
        agent.chat(history,"Ne yapabilirim?",ConversationDomain.OPERATIONS);
        var result=mapper.readTree(history.get(2).path("output").asText());
        assertThat(result.size()).isEqualTo(3);
        assertThat(result.get(0).path("serviceCode").asText()).isEqualTo("GIB");
        assertThat(result.get(0).path("canUpdate").asBoolean()).isFalse();
    }

    @Test void missingClientIsNotInferredAndNeverQueriesCache() {
        var response=mapper.createObjectNode();
        response.putArray("output").addObject().put("type","function_call").put("name","find_cache").put("call_id","missing-client")
            .put("arguments",mapper.createObjectNode().put("serviceCode","GIB").put("requestContent","{}").toString());
        when(model.respond(any(),any())).thenReturn(response,mapper.readTree("{\"output\":[]}"));
        var history=mapper.createArrayNode();
        var result=agent.chat(history,"GIB kaydını görüntüle",ConversationDomain.OPERATIONS);
        assertThat(result.records()).isEmpty();
        assertThat(history.get(2).path("output").asText()).contains("CLIENT_REQUIRED");
        verifyNoInteractions(editor);
    }

    @Test void fabricatedWriteToolCannotWrite() {
        when(model.respond(any(),any())).thenReturn(mapper.readTree("{\"output\":[{\"type\":\"function_call\",\"name\":\"confirm\",\"call_id\":\"c1\",\"arguments\":\"{}\"}]}"),
            mapper.readTree("{\"output\":[{\"type\":\"message\",\"content\":[{\"type\":\"output_text\",\"text\":\"Onay gerekli\"}]}]}"));
        var history=mapper.createArrayNode();agent.chat(history,"Kaydet", ConversationDomain.CACHE);
        verifyNoInteractions(editor);
        assertThat(history.toString()).contains("Tool not allowed");
    }
    @Test void repeatedToolCallsAreBoundedAndDoNotCommitPartialHistory() {
        when(editor.serviceCodes()).thenReturn(java.util.List.of("GIB"));
        when(model.respond(any(),any())).thenReturn(mapper.readTree("{\"output\":[{\"type\":\"function_call\",\"name\":\"list_services\",\"call_id\":\"c1\",\"arguments\":\"{}\"}]}"));
        var history=mapper.createArrayNode();
        assertThatThrownBy(()->agent.chat(history,"Listele", ConversationDomain.CACHE)).hasMessageContaining("adım sınırına");
        assertThat(history).isEmpty();verify(model,times(5)).respond(any(),any());
    }
}
