package com.example.cacher;

import com.example.cacher.agent.*;
import com.example.cacher.exception.ProxyException;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class OpenRouterAgentModelTest {
    final JsonMapper mapper=new JsonMapper();
    final HttpClient client=mock(HttpClient.class);
    final AgentInstructions instructions=new AgentInstructions(new ByteArrayResource("Genel".getBytes()),new ByteArrayResource("Skill".getBytes()));
    OpenRouterAgentModel model(String key) { return new OpenRouterAgentModel(new AgentProperties(true,key,"z-ai/glm-5.3-flash"),client,mapper,instructions); }
    @SuppressWarnings("unchecked") HttpResponse<String> response(int status,String body) {
        HttpResponse<String> response=mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);when(response.body()).thenReturn(body);return response;
    }
    JsonNode requestBody(HttpRequest request) {
        var subscriber=HttpResponse.BodySubscribers.ofString(StandardCharsets.UTF_8);
        request.bodyPublisher().orElseThrow().subscribe(new java.util.concurrent.Flow.Subscriber<java.nio.ByteBuffer>() {
            public void onSubscribe(java.util.concurrent.Flow.Subscription s){subscriber.onSubscribe(s);}
            public void onNext(java.nio.ByteBuffer b){subscriber.onNext(List.of(b));}
            public void onError(Throwable e){subscriber.onError(e);}
            public void onComplete(){subscriber.onComplete();}
        });
        return mapper.readTree(subscriber.getBody().toCompletableFuture().join());
    }
    @Test void replaysParallelToolsAndReasoningWithoutDuplicatingMessages() throws Exception {
        List<JsonNode> requests=new ArrayList<>();
        String first="""
            {"choices":[{"finish_reason":"tool_calls","message":{"role":"assistant","content":null,"reasoning":"internal reasoning",
              "reasoning_details":[{"type":"reasoning.text","text":"opaque reasoning","index":0}],
              "tool_calls":[{"id":"n1","type":"function","function":{"name":"list_services","arguments":"{}"}},
              {"id":"n2","type":"function","function":{"name":"find_cache","arguments":"{}"}}]}}]}
            """;
        String second="""
            {"choices":[{"finish_reason":"stop","message":{"role":"assistant","content":"Kayıt bulundu."}}]}
            """;
        when(client.send(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any())).thenAnswer(i->{
            HttpRequest request=i.getArgument(0);
            assertThat(request.uri().toString()).isEqualTo("https://openrouter.ai/api/v1/chat/completions");
            assertThat(request.headers().firstValue("Authorization")).contains("Bearer test-key");
            assertThat(request.headers().firstValue("x-goog-api-key")).isEmpty();
            requests.add(requestBody(request));
            return response(200,requests.size()==1?first:second);
        });
        var input=mapper.createArrayNode();input.addObject().put("role","user").put("content","MERSIS servisindeki tam request içeriğiyle kaydı bul");
        var tools=(tools.jackson.databind.node.ArrayNode)mapper.readTree("""
            [{"type":"function","name":"find_cache","description":"Bul","strict":true,
              "parameters":{"type":"object","properties":{"requestContent":{"type":"string"}},"required":["requestContent"],"additionalProperties":false}}]
            """);
        var agent=model("test-key");
        var result=agent.respond(input,tools);
        result.path("output").forEach(input::add);
        for(var event:result.path("output")) if(event.path("type").asText().equals("function_call"))
            input.addObject().put("type","function_call_output").put("call_id",event.path("call_id").asText()).put("output","{\"found\":true}");
        var finalResult=agent.respond(input,tools);
        assertThat(finalResult.toString()).contains("Kayıt bulundu.");
        var messages=requests.get(1).path("messages");
        assertThat(messages.size()).isEqualTo(5);
        assertThat(messages.get(2)).isEqualTo(mapper.readTree(first).path("choices").get(0).path("message"));
        assertThat(messages.get(3).path("role").asText()).isEqualTo("tool");
        assertThat(messages.get(3).path("tool_call_id").asText()).isEqualTo("n1");
        assertThat(messages.get(4).path("tool_call_id").asText()).isEqualTo("n2");
        assertThat(requests.get(0).path("tools").get(0).path("function").path("parameters").path("required").get(0).asText()).isEqualTo("requestContent");
        assertThat(requests.get(0).path("model").asText()).isEqualTo("z-ai/glm-5.3-flash");
        assertThat(requests.get(0).path("stream").asBoolean()).isFalse();
        for (JsonNode request:requests) {
            assertThat(request.path("provider")).isEqualTo(mapper.readTree("""
                {"only":["fireworks/spot/flex"],"order":["fireworks/spot/flex"],"allow_fallbacks":false,"require_parameters":true}
                """));
            assertThat(request.has("chat_template_kwargs")).isFalse();
            assertThat(request.has("models")).isFalse();
        }
    }
    @Test void quotaErrorsDoNotRetryOrLeakProviderBody() throws Exception {
        var quota=response(429,"sensitive-provider-body");
        when(client.send(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any())).thenReturn(quota);
        assertThatThrownBy(()->model("test-key").respond(mapper.createArrayNode(),mapper.createArrayNode()))
            .isInstanceOfSatisfying(ProxyException.class,e->{assertThat(e.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);assertThat(e.getMessage()).doesNotContain("sensitive");});
        verify(client,times(1)).send(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any());
    }
    @Test void insufficientCreditsAreReportedWithoutRetry() throws Exception {
        var credits=response(402,"sensitive-provider-body");
        when(client.send(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any())).thenReturn(credits);
        assertThatThrownBy(()->model("test-key").respond(mapper.createArrayNode(),mapper.createArrayNode()))
            .isInstanceOfSatisfying(ProxyException.class,e->{
                assertThat(e.getStatus()).isEqualTo(HttpStatus.PAYMENT_REQUIRED);
                assertThat(e.getCode()).isEqualTo("AGENT_INSUFFICIENT_CREDITS");
                assertThat(e.getMessage()).doesNotContain("sensitive");
            });
        verify(client,times(1)).send(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any());
    }
    @Test void noAvailableProviderReportsRoutingErrorWithoutApplicationRetry() throws Exception {
        var unavailable=response(404,"no endpoints");
        when(client.send(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any())).thenReturn(unavailable);
        assertThatThrownBy(()->model("test-key").respond(mapper.createArrayNode(),mapper.createArrayNode()))
            .hasMessageContaining("uygun sağlayıcı bulunamadı").hasMessageContaining("OpenRouter yönlendirme");
        verify(client,times(1)).send(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any());
    }
    @Test void configurationAndProviderErrorsDoNotLeakResponseBodies() throws Exception {
        for (int status:List.of(400,401,403,404,500,503)) {
            var failed=response(status,"sensitive-provider-body");
            when(client.send(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any()))
                .thenReturn(failed);
            assertThatThrownBy(()->model("test-key").respond(mapper.createArrayNode(),mapper.createArrayNode()))
                .isInstanceOfSatisfying(ProxyException.class,e->{
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(e.getCode()).isEqualTo(status==404?"AGENT_PROVIDER_UNAVAILABLE":status<500?"AGENT_CONFIGURATION_ERROR":"AGENT_PROVIDER_ERROR");
                    assertThat(e.getMessage()).doesNotContain("sensitive");
                });
        }
    }
    @Test void networkAndTimeoutFailuresHaveDistinctErrors() throws Exception {
        when(client.send(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any()))
            .thenThrow(new HttpTimeoutException("timeout"),new java.io.IOException("connection"));
        assertThatThrownBy(()->model("test-key").respond(mapper.createArrayNode(),mapper.createArrayNode()))
            .isInstanceOfSatisfying(ProxyException.class,e->assertThat(e.getStatus()).isEqualTo(HttpStatus.GATEWAY_TIMEOUT));
        assertThatThrownBy(()->model("test-key").respond(mapper.createArrayNode(),mapper.createArrayNode()))
            .isInstanceOfSatisfying(ProxyException.class,e->assertThat(e.getCode()).isEqualTo("AGENT_NETWORK_ERROR"));
    }
    @Test void malformedToolArgumentsAndDuplicateIdsAreRejected() throws Exception {
        for (String arguments:List.of("", "[]", "null", "{broken")) {
            var message=mapper.createObjectNode().put("role","assistant");
            message.putArray("tool_calls").addObject().put("id","a").put("type","function")
                .putObject("function").put("name","list_services").put("arguments",arguments);
            var body=mapper.createObjectNode();
            body.putArray("choices").addObject().put("finish_reason","tool_calls").set("message",message);
            var malformed=response(200,body.toString());
            when(client.send(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any())).thenReturn(malformed);
            assertThatThrownBy(()->model("test-key").respond(mapper.createArrayNode(),mapper.createArrayNode())).isInstanceOf(ProxyException.class);
        }
        String duplicate="""
            {"choices":[{"finish_reason":"tool_calls","message":{"role":"assistant","tool_calls":[
            {"id":"a","type":"function","function":{"name":"list_services","arguments":"{}"}},
            {"id":"a","type":"function","function":{"name":"list_services","arguments":"{}"}}]}}]}
            """;
        var duplicateResponse=response(200,duplicate);
        when(client.send(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any())).thenReturn(duplicateResponse);
        assertThatThrownBy(()->model("test-key").respond(mapper.createArrayNode(),mapper.createArrayNode())).isInstanceOf(ProxyException.class);
    }
    @Test void oldProviderHistoryIsRejectedWithoutCallingOpenRouter() {
        var input=mapper.createArrayNode();
        input.addObject().put("type","provider_message").putObject("content").put("role","model");
        assertThatThrownBy(()->model("test-key").respond(input,mapper.createArrayNode())).hasMessageContaining("yeni sohbet");
        verifyNoInteractions(client);
    }
    @Test void missingKeyDoesNotCallProvider() {
        assertThatThrownBy(()->model("").respond(mapper.createArrayNode(),mapper.createArrayNode())).hasMessageContaining("OPENROUTER_API_KEY");
        verifyNoInteractions(client);
    }
    @Test void blockedTruncatedAndMalformedResponsesAreRejected() throws Exception {
        for(String body:List.of("{}","{", "{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"role\":\"assistant\",\"content\":\"yarım\"}}]}", "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"role\":\"assistant\",\"content\":null,\"reasoning\":\"private\"}}]}")) {
            var invalid=response(200,body);
            when(client.send(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any())).thenReturn(invalid);
            assertThatThrownBy(()->model("test-key").respond(mapper.createArrayNode(),mapper.createArrayNode())).isInstanceOf(ProxyException.class);
        }
    }
}
