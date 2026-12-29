package com.example.cacher.agent;

import com.example.cacher.exception.ProxyException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.io.IOException;
import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.*;
import tools.jackson.databind.node.*;

/** OpenRouter Chat Completions adapter for the agent's internal tool-call events. */
@Component
public class OpenRouterAgentModel implements AgentModel {
    private final AgentProperties properties;
    private final HttpClient client;
    private final ObjectMapper mapper;
    private final AgentInstructions instructions;
    public OpenRouterAgentModel(AgentProperties properties, HttpClient client, ObjectMapper mapper, AgentInstructions instructions) {
        this.properties=properties; this.client=client; this.mapper=mapper; this.instructions=instructions;
    }
    public JsonNode respond(ArrayNode input, ArrayNode tools) {
        if (properties.apiKey()==null || properties.apiKey().isBlank() || properties.model()==null || !properties.model().matches("[a-zA-Z0-9._-]+/[a-zA-Z0-9._-]+"))
            throw error(HttpStatus.SERVICE_UNAVAILABLE,"AGENT_NOT_CONFIGURED","OPENROUTER_API_KEY ve geçerli CACHER_AGENT_MODEL ayarlanmalı.");
        ObjectNode body=mapper.createObjectNode().put("model",properties.model()).put("stream",false).put("max_tokens",8192)
            .put("reasoning_effort","low");
        ObjectNode provider=body.putObject("provider").put("allow_fallbacks",false).put("require_parameters",true);
        provider.putArray("only").add("fireworks/spot/flex");
        provider.putArray("order").add("fireworks/spot/flex");
        body.set("messages",messages(input));
        if (!tools.isEmpty()) {
            ArrayNode declarations=body.putArray("tools");
            for (JsonNode tool:tools) {
                ObjectNode function=declarations.addObject().put("type","function").putObject("function")
                    .put("name",tool.path("name").asText()).put("description",tool.path("description").asText());
                function.set("parameters",tool.path("parameters").deepCopy());
            }
            body.put("tool_choice","auto");
        }
        try {
            var request=HttpRequest.newBuilder(URI.create("https://openrouter.ai/api/v1/chat/completions"))
                .timeout(Duration.ofSeconds(120)).header("Authorization","Bearer "+properties.apiKey())
                .header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body))).build();
            var response=client.send(request,HttpResponse.BodyHandlers.ofString());
            if (response.statusCode()==402) throw error(HttpStatus.PAYMENT_REQUIRED,"AGENT_INSUFFICIENT_CREDITS","OpenRouter kredisi yetersiz. Hesap bakiyenizi kontrol edin.");
            if (response.statusCode()==404) throw error(HttpStatus.BAD_GATEWAY,"AGENT_PROVIDER_UNAVAILABLE","Seçilen model için uygun sağlayıcı bulunamadı. Model erişimini ve OpenRouter yönlendirme ayarlarını kontrol edin.");
            if (response.statusCode()==429) throw error(HttpStatus.TOO_MANY_REQUESTS,"AGENT_QUOTA_EXCEEDED","OpenRouter kotası veya istek limiti aşıldı. Hesap limitlerini kontrol edip daha sonra deneyin.");
            if (Set.of(400,401,403).contains(response.statusCode()))
                throw error(HttpStatus.BAD_GATEWAY,"AGENT_CONFIGURATION_ERROR","OpenRouter API anahtarını ve model erişimini kontrol edin (HTTP "+response.statusCode()+").");
            if (response.statusCode()!=200) throw error(HttpStatus.BAD_GATEWAY,"AGENT_PROVIDER_ERROR","OpenRouter isteği tamamlayamadı (HTTP "+response.statusCode()+").");
            return normalize(mapper.readTree(response.body()));
        } catch (HttpTimeoutException e) {
            throw error(HttpStatus.GATEWAY_TIMEOUT,"AGENT_TIMEOUT","OpenRouter yanıt süresi doldu.");
        } catch (IOException e) {
            throw error(HttpStatus.BAD_GATEWAY,"AGENT_NETWORK_ERROR","OpenRouter API'ye erişilemedi.");
        } catch (tools.jackson.core.JacksonException e) {
            throw error(HttpStatus.BAD_GATEWAY,"AGENT_INVALID_RESPONSE","OpenRouter API'den geçersiz yanıt alındı.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw error(HttpStatus.SERVICE_UNAVAILABLE,"AGENT_INTERRUPTED","Model isteği kesildi.");
        }
    }
    private ArrayNode messages(ArrayNode input) {
        ArrayNode messages=mapper.createArrayNode();
        messages.addObject().put("role","system").put("content",instructions.content());
        Set<String> calls=new HashSet<>();
        for (JsonNode item:input) {
            String type=item.path("type").asText();
            if (item.path("role").asText().equals("user")) {
                messages.addObject().put("role","user").put("content",item.path("content").asText());
            } else if (type.equals("provider_message")) {
                JsonNode content=item.path("content");
                if (!content.path("role").asText().equals("assistant"))
                    throw error(HttpStatus.BAD_REQUEST,"AGENT_HISTORY_INVALID","Sohbet geçmişi uyumsuz; yeni sohbet başlatın.");
                messages.add(content.deepCopy());
                for (JsonNode call:content.path("tool_calls")) calls.add(call.path("id").asText());
            } else if (type.equals("function_call_output")) {
                String id=item.path("call_id").asText();
                if (!calls.remove(id)) throw error(HttpStatus.BAD_REQUEST,"AGENT_HISTORY_INVALID","Sohbet araç geçmişi uyumsuz; yeni sohbet başlatın.");
                messages.addObject().put("role","tool").put("tool_call_id",id).put("content",item.path("output").asText());
            }
            // Normalized function_call/message events are already represented by provider_message.
        }
        if (!calls.isEmpty()) throw error(HttpStatus.BAD_REQUEST,"AGENT_HISTORY_INVALID","Sohbet araç sonucu eksik; yeni sohbet başlatın.");
        return messages;
    }
    private JsonNode normalize(JsonNode response) {
        if (response==null || !response.isObject())
            throw error(HttpStatus.BAD_GATEWAY,"AGENT_INVALID_RESPONSE","OpenRouter API'den geçersiz yanıt alındı.");
        JsonNode choice=response.path("choices").path(0);
        String finish=choice.path("finish_reason").asText();
        JsonNode message=choice.path("message");
        if (!Set.of("stop","tool_calls").contains(finish) || !message.path("role").asText().equals("assistant"))
            throw error(HttpStatus.BAD_GATEWAY,"AGENT_INCOMPLETE","OpenRouter yanıtı tamamlanamadı veya engellendi; isteği sadeleştirin.");
        ObjectNode result=mapper.createObjectNode().put("status","completed");
        ArrayNode output=result.putArray("output");
        ObjectNode history=mapper.createObjectNode().put("role","assistant");
        if (message.path("content").isTextual()) history.set("content",message.get("content")); else history.putNull("content");
        if (message.path("reasoning").isTextual()) history.set("reasoning",message.get("reasoning"));
        if (message.path("reasoning_details").isArray()) history.set("reasoning_details",message.get("reasoning_details").deepCopy());
        output.addObject().put("type","provider_message").set("content",history);
        JsonNode calls=message.path("tool_calls");
        boolean hasCalls=calls.isArray() && !calls.isEmpty();
        if (hasCalls != finish.equals("tool_calls") || (message.hasNonNull("tool_calls") && !calls.isArray()))
            throw error(HttpStatus.BAD_GATEWAY,"AGENT_INVALID_RESPONSE","OpenRouter araç yanıtı geçersiz.");
        Set<String> ids=new HashSet<>();
        if (hasCalls) {
            history.set("tool_calls",calls.deepCopy());
            for (JsonNode call:calls) {
                JsonNode function=call.path("function");
                String id=call.path("id").asText();
                if (!call.path("id").isTextual() || id.isBlank() || !ids.add(id) || !call.path("type").asText().equals("function")
                        || !function.path("name").isTextual() || function.path("name").asText().isBlank()
                        || !function.path("arguments").isTextual() || !objectArguments(function.path("arguments").asText()))
                    throw error(HttpStatus.BAD_GATEWAY,"AGENT_INVALID_RESPONSE","OpenRouter araç çağrısı geçersiz.");
                output.addObject().put("type","function_call").put("name",function.path("name").asText())
                    .put("call_id",id).put("arguments",function.path("arguments").asText());
            }
        }
        String text=message.path("content").asText("");
        if (!text.isBlank()) output.addObject().put("type","message").putArray("content").addObject().put("type","output_text").put("text",text);
        if (!hasCalls && text.isBlank()) throw error(HttpStatus.BAD_GATEWAY,"AGENT_EMPTY_RESPONSE","OpenRouter boş yanıt döndürdü.");
        return result;
    }
    private boolean objectArguments(String value) {
        JsonNode parsed=mapper.readTree(value);
        return parsed!=null && parsed.isObject();
    }
    private ProxyException error(HttpStatus status,String code,String message) { return new ProxyException(status,code,message); }
}
