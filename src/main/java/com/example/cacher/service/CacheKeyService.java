package com.example.cacher.service;
import org.springframework.stereotype.Service;
import tools.jackson.databind.*;
import tools.jackson.databind.node.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
@Service
public class CacheKeyService {
    private final ObjectMapper mapper;
    public CacheKeyService(ObjectMapper mapper) { this.mapper = mapper; }
    public String canonicalContent(JsonNode body) {
        return mapper.writeValueAsString(canonicalize(body));
    }
    public String generate(Long externalServiceId, String url, JsonNode body) {
        return generate("v2", externalServiceId, url, body);
    }
    private String generate(String namespace, Long externalServiceId, String url, JsonNode body) {
        ArrayNode key = mapper.createArrayNode().add(namespace).add(externalServiceId).add(url).add("POST").add("application/json");
        key.add(canonicalize(body));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(mapper.writeValueAsString(key).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException("SHA-256 unavailable", e); }
    }
    private JsonNode canonicalize(JsonNode node) {
        if (node.isObject()) {
            ObjectNode sorted = mapper.createObjectNode();
            node.properties().stream().sorted(Map.Entry.comparingByKey())
                .forEach(entry -> sorted.set(entry.getKey(), canonicalize(entry.getValue())));
            return sorted;
        }
        if (node.isArray()) {
            ArrayNode array = mapper.createArrayNode();
            node.forEach(child -> array.add(canonicalize(child)));
            return array;
        }
        return node;
    }
}
