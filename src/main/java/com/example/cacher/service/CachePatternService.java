package com.example.cacher.service;

import com.example.cacher.exception.ProxyException;
import com.example.cacher.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.*;

import java.util.*;

@Service
public class CachePatternService {
    private final CacheDefinitionRepository definitions;
    private final RequestKeyPatternRepository requests;
    private final ResponseKeyPatternRepository responses;
    private final ResponseItemPathValueRepository values;
    private final ObjectMapper mapper;

    public CachePatternService(CacheDefinitionRepository definitions, RequestKeyPatternRepository requests,
            ResponseKeyPatternRepository responses, ResponseItemPathValueRepository values,
            ObjectMapper mapper) {
        this.definitions = definitions;
        this.requests = requests;
        this.responses = responses;
        this.values = values;
        this.mapper = mapper;
    }

    public record ResponseRule(PatternExpression expression, List<List<String>> allowedValues) {}
    public record Rules(List<PatternExpression> requests, List<ResponseRule> responses) {
        public boolean cacheEnabled() { return !requests.isEmpty() && !responses.isEmpty(); }
    }

    /** Compile once, before a paid call, so malformed configuration cannot incur a service charge. */
    public Rules load(Long usageId) {
        List<PatternExpression> requestRules = new ArrayList<>();
        List<ResponseRule> responseRules = new ArrayList<>();
        List<com.example.cacher.entity.RequestKeyPattern> requestRows = new ArrayList<>();
        List<com.example.cacher.entity.ResponseKeyPattern> responseRows = new ArrayList<>();
        for (var definition : definitions.findByServiceUsageIdOrderByIdAsc(usageId)) {
            requestRows.addAll(requests.findByCacheDefinitionIdOrderByIdAsc(definition.getId()));
            responseRows.addAll(responses.findByCacheDefinitionIdOrderByIdAsc(definition.getId()));
        }
        if (requestRows.isEmpty() || responseRows.isEmpty()) return new Rules(List.of(), List.of());
        for (var pattern : requestRows) {
            requestRules.add(PatternExpression.compile(pattern.getItemPath(), pattern.getPatternOrder()));
        }
        for (var pattern : responseRows) {
            var expression = PatternExpression.compile(pattern.getItemPath(), pattern.getPatternOrder());
            var allowed = values.findByResponseKeyPatternIdOrderByIdAsc(pattern.getId()).stream()
                    .map(value -> expression.expectedValues(value.getItemPathValue())).toList();
            responseRules.add(new ResponseRule(expression, allowed));
        }
        return new Rules(List.copyOf(requestRules), List.copyOf(responseRules));
    }

    public String key(Rules rules, JsonNode body) {
        return RequestPatternKey.generate(rules.requests(), body);
    }

    /** All patterns must match; multiple value rows for one pattern are alternatives. */
    public boolean accepts(Rules rules, String content) {
        if (rules.responses().isEmpty()) return false;
        JsonNode body;
        try {
            body = mapper.readTree(content);
        } catch (tools.jackson.core.JacksonException ex) {
            throw new ProxyException(HttpStatus.BAD_GATEWAY, "RESPONSE_PATTERN_MISMATCH",
                    "Dış servis response body geçerli JSON olmalı ve tanımlı response pattern alanlarını içermelidir.");
        }
        boolean matches = true;
        for (var rule : rules.responses()) {
            var actual = rule.expression().values(body, false);
            if (!rule.allowedValues().isEmpty() && !rule.allowedValues().contains(actual)) matches = false;
        }
        return matches;
    }

    public boolean reusable(Rules rules, String cachedContent) {
        try {
            return accepts(rules, cachedContent);
        } catch (ProxyException ex) {
            if (!ex.getCode().equals("RESPONSE_PATTERN_MISMATCH")) throw ex;
            return false; // Old or edited responses must also satisfy the current rules before a hit.
        }
    }
}
