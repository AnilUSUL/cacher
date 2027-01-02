package com.example.cacher;

import com.example.cacher.agent.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.*;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AgentInstructionsTest {
    private Resource text(String value) { return new ByteArrayResource(value.getBytes(StandardCharsets.UTF_8)); }

    @Test void skillHasValidMetadataAndBody() throws Exception {
        String skill = new ClassPathResource("agent/skills/cache-update/SKILL.md").getContentAsString(StandardCharsets.UTF_8);
        String[] parts = skill.split("---\\R", 3);
        assertThat(parts).hasSize(3);
        java.util.Map<String,Object> metadata = new org.yaml.snakeyaml.Yaml().load(parts[1]);
        assertThat(metadata).containsEntry("name", "cache-update");
        assertThat(metadata.get("description")).isInstanceOf(String.class);
        assertThat((String)metadata.get("description")).isNotBlank();
        assertThat(parts[2]).isNotBlank().doesNotContain("TODO", "[INSERT");
    }

    @Test void rejectsMissingAndBlankInstructionsAtStartup() {
        assertThatThrownBy(() -> new AgentInstructions(new ClassPathResource("agent/missing.md"), text("skill")))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("Cannot read");
        assertThatThrownBy(() -> new AgentInstructions(text("general"), text(" \n")))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("empty");
    }

    @Test void packagedInstructionsDescribeGenericCacheSearchAndManualEditing() {
        var instructions=new AgentInstructions(new ClassPathResource("agent/AGENTS.md"),
            new ClassPathResource("agent/skills/cache-update/SKILL.md"));
        assertThat(instructions.content()).contains(
            "Yalnızca `list_services` ve `find_cache` araçlarını kullan.",
            "Her arama için client kodu, servis kodu ve tam request JSON gerekir.",
            "Response alanlarına özel varsayılan değer veya örnek liste elemanı ekleme.");
    }

    @Test void preservesUtf8AndLoadsOnlyOnce() {
        byte[] source="Türkçe: şirket".getBytes(StandardCharsets.UTF_8);
        var instructions=new AgentInstructions(new ByteArrayResource(source),text("Güncelleme akışı"));
        java.util.Arrays.fill(source,(byte)'x');
        assertThat(instructions.content()).isEqualTo("Türkçe: şirket\n\nGüncelleme akışı");
    }

    @Test void sendsBothPackagedResourcesAsModelInstructions() throws Exception {
        var general=new ClassPathResource("agent/AGENTS.md");
        var skill=new ClassPathResource("agent/skills/cache-update/SKILL.md");
        var instructions=new AgentInstructions(general,skill);
        var mapper=new JsonMapper();
        var client=mock(HttpClient.class);
        @SuppressWarnings("unchecked") HttpResponse<String> response=mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn("{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"role\":\"assistant\",\"content\":\"Hazır\"}}]}");
        when(client.send(any(HttpRequest.class), org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any()))
            .thenAnswer(invocation -> {
                HttpRequest request=invocation.getArgument(0);
                var subscriber=HttpResponse.BodySubscribers.ofString(StandardCharsets.UTF_8);
                request.bodyPublisher().orElseThrow().subscribe(new java.util.concurrent.Flow.Subscriber<java.nio.ByteBuffer>() {
                    public void onSubscribe(java.util.concurrent.Flow.Subscription subscription) { subscriber.onSubscribe(subscription); }
                    public void onNext(java.nio.ByteBuffer buffer) { subscriber.onNext(java.util.List.of(buffer)); }
                    public void onError(Throwable error) { subscriber.onError(error); }
                    public void onComplete() { subscriber.onComplete(); }
                });
                var body=mapper.readTree(subscriber.getBody().toCompletableFuture().join());
                String expected=general.getContentAsString(StandardCharsets.UTF_8).strip()+"\n\n"
                    +skill.getContentAsString(StandardCharsets.UTF_8).strip();
                assertThat(body.path("messages").get(0).path("content").asText()).isEqualTo(expected);
                assertThat(request.uri().getHost()).isEqualTo("openrouter.ai");
                assertThat(request.headers().firstValue("Authorization")).contains("Bearer test-key");
                return response;
            });
        var model=new OpenRouterAgentModel(new AgentProperties(true,"test-key","z-ai/glm-5.3-flash"),client,mapper,instructions);
        model.respond(mapper.createArrayNode(),mapper.createArrayNode());
        verify(client).send(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any());
    }
}
