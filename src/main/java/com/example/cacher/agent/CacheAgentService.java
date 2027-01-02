package com.example.cacher.agent;

import java.util.*;
import com.example.cacher.agent.security.AgentAuthorization;
import com.example.cacher.agent.conversation.ConversationDomain;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import com.example.cacher.exception.ProxyException;
import tools.jackson.databind.*;
import tools.jackson.databind.node.ArrayNode;

@Service
public class CacheAgentService {
    private final AgentModel model;
    private final CacheEditorService editor;
    private final ObjectMapper mapper;
    private final AgentAuthorization authorization;
    public CacheAgentService(AgentModel model, CacheEditorService editor, ObjectMapper mapper, AgentAuthorization authorization) {
        this.model=model; this.editor=editor; this.mapper=mapper; this.authorization=authorization;
    }
    public record Reply(String message, List<CacheEditorService.CacheView> records, Map<Long,String> recordActions) {}
    public Reply chat(ArrayNode history, String message, ConversationDomain domain) {
        authorization.requireRead();
        // Commit conversation only on success; never retain half-finished tool calls on failure.
        ArrayNode input=history.deepCopy();
        input.addObject().put("role","user").put("content",message);
        checkHistoryLimit(input);
        Map<Long,CacheEditorService.CacheView> found=new LinkedHashMap<>();
        Map<Long,String> actions=new LinkedHashMap<>();
        for (int round=0; round<5; round++) {
            authorization.requireRead();
            JsonNode response=model.respond(input,tools(domain));
            if (!response.path("status").asText("completed").equals("completed") || !response.path("output").isArray())
                throw new ProxyException(HttpStatus.BAD_GATEWAY,"AGENT_INCOMPLETE","Model yanıtı tamamlanamadı; tekrar deneyin.");
            var output=response.path("output");
            output.forEach(input::add); // preserve reasoning and function-call items
            checkHistoryLimit(input);
            int calls=0;
            StringBuilder text=new StringBuilder();
            for (JsonNode item:output) {
                if (item.path("type").asText().equals("function_call")) {
                    if (++calls>4) throw new ProxyException(HttpStatus.BAD_GATEWAY,"AGENT_TOOL_LIMIT","Çok fazla araç çağrısı.");
                    String result;
                    try { result=runTool(item.path("name").asText(),mapper.readTree(item.path("arguments").asText()),found,actions,domain); }
                    catch (org.springframework.security.access.AccessDeniedException e) {
                        if (domain != ConversationDomain.OPERATIONS) throw e;
                        result="{\"error\":\"FORBIDDEN\",\"message\":\"Bu işlem için yetkiniz yok. Başka işlem yapılmadı.\"}";
                    }
                    catch (ProxyException e) { result=mapper.writeValueAsString(Map.of("error",e.getCode(),"message",e.getMessage())); }
                    catch (IllegalArgumentException | tools.jackson.core.JacksonException e) { result="{\"error\":\"Invalid tool arguments\"}"; }
                    input.addObject().put("type","function_call_output").put("call_id",item.path("call_id").asText()).put("output",result);
                }
                if (item.path("type").asText().equals("message")) {
                    for (var content:item.path("content")) {
                        if (content.path("type").asText().equals("output_text")) text.append(content.path("text").asText());
                    }
                }
            }
            checkHistoryLimit(input);
            if (calls==0) {
                authorization.requireRead();
                history.removeAll(); history.addAll(input);
                return new Reply(text.isEmpty()?"Yapmak istediğiniz işlemi kısaca anlatabilir misiniz?":text.toString(),List.copyOf(found.values()),Map.copyOf(actions));
            }
        }
        throw new ProxyException(HttpStatus.BAD_GATEWAY,"AGENT_STEP_LIMIT","Agent adım sınırına ulaştı; isteği sadeleştirin.");
    }
    private void checkHistoryLimit(ArrayNode input) {
        if (input.size()>100 || mapper.writeValueAsString(input).length()>60_000)
            throw new ProxyException(HttpStatus.BAD_REQUEST,"CONVERSATION_LIMIT","Yeni bir sohbet başlatın.");
    }
    private String runTool(String name, JsonNode args, Map<Long,CacheEditorService.CacheView> found, Map<Long,String> actions, ConversationDomain domain) {
        authorization.requireRead();
        if (name.equals("list_services")) {
            var codes=editor.serviceCodes();
            if (domain != ConversationDomain.OPERATIONS) return mapper.writeValueAsString(codes);
            var clientCodes=editor.clientCodes();
            return mapper.writeValueAsString(codes.stream().map(code -> Map.of("serviceCode",code,
                    "canRead",true,"canUpdate",authorization.canUpdate(),"clientCodes",clientCodes)).toList());
        }
        if (!name.equals("find_cache")) return "{\"error\":\"Tool not allowed\"}";
        authorization.requireRead();
        String operation = domain == ConversationDomain.OPERATIONS ? args.path("operation").asText("VIEW")
                : (authorization.canUpdate() ? "UPDATE" : "VIEW");
        if (!Set.of("VIEW", "UPDATE").contains(operation)) throw new IllegalArgumentException("Invalid operation");
        if (operation.equals("UPDATE")) authorization.requireUpdate();
        if (args.path("clientCode").asText().isBlank())
            throw new ProxyException(HttpStatus.BAD_REQUEST,"CLIENT_REQUIRED","Cache araması için client kodunu kullanıcıdan alın; tahmin etmeyin.");
        CacheEditorService.CacheView c=editor.find(args.path("clientCode").asText(),args.path("serviceCode").asText(),args.path("requestContent").asText());
        authorization.requireRead();
        found.put(c.id(),c);
        actions.put(c.id(),operation);
        // Response bodies go to the user's editor, not to the model.
        boolean canUpdate = authorization.canUpdate() && !c.expired();
        return mapper.writeValueAsString(Map.of("cacheId",c.id(),"version",c.version(),"serviceCode",c.serviceCode(),"found",true,
                "canUpdate",canUpdate,"expired",c.expired(),"operation",operation,"nextStep",operation.equals("UPDATE") && canUpdate ? "Düzenle" : "Görüntüle",
                "clientCode",c.clientCode(),"serviceUsageId",c.serviceUsageId()));
    }
    private ArrayNode tools(ConversationDomain domain) {
        var definitions = (ArrayNode)mapper.readTree("""
            [
              {"type":"function","name":"list_services","description":"Kayıtlı servis kodlarını listeler.","strict":true,
               "parameters":{"type":"object","properties":{},"required":[],"additionalProperties":false}},
              {"type":"function","name":"find_cache","description":"Client kodu, servis kodu ve tam JSON request content ile o client'ın en güncel istek kaydına bağlı cache bulur.","strict":true,
               "parameters":{"type":"object","properties":{"clientCode":{"type":"string","description":"Kullanıcının seçtiği client_system kodu; belirsizse sor, tahmin etme."},"serviceCode":{"type":"string"},"requestContent":{"type":"string","description":"Request body tamamının geçerli JSON metni; tüm alanları ve değerlerini koru."}},
               "required":["clientCode","serviceCode","requestContent"],"additionalProperties":false}}
            ]
            """);
        if (domain == ConversationDomain.OPERATIONS) {
            for (int i=1;i<definitions.size();i++) {
                var parameters=(tools.jackson.databind.node.ObjectNode)definitions.get(i).path("parameters");
                var operation=((tools.jackson.databind.node.ObjectNode)parameters.path("properties")).putObject("operation");
                operation.put("type","string").put("description","Kullanıcı görüntüleme istiyorsa VIEW; açıkça güncelleme istiyorsa UPDATE. Belirsizse sor. Yetki işlem niyeti değildir.");
                var modes=operation.putArray("enum").add("VIEW");
                if (authorization.canUpdate()) modes.add("UPDATE");
                ((ArrayNode)parameters.path("required")).add("operation");
            }
        }
        return definitions;
    }
}
