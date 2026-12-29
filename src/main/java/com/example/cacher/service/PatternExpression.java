package com.example.cacher.service;

import com.example.cacher.exception.ProxyException;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;

import java.util.*;

/** A small field-path grammar, not an executable expression or a general JSONPath evaluator. */
public record PatternExpression(List<String> paths, boolean ordered) {
    public PatternExpression {
        paths = List.copyOf(paths);
    }

    public static PatternExpression compile(String expression, Integer order) {
        if (order == null || (order != 0 && order != 1)) {
            throw configuration("pattern_order yalnızca 0 veya 1 olabilir.");
        }
        if (expression == null || expression.isBlank()) {
            throw configuration("item_path boş olamaz.");
        }
        List<String> paths = new ArrayList<>();
        for (String part : expression.split("\\+", -1)) {
            String path = part.trim();
            if (path.startsWith("$.")) path = path.substring(2);
            if (!path.matches("[\\p{L}_][\\p{L}\\p{N}_-]*(\\.[\\p{L}_][\\p{L}\\p{N}_-]*)*")) {
                throw configuration("item_path, + ile ayrılmış alan adları veya noktalı alan yolları içermelidir.");
            }
            if (paths.contains(path)) throw configuration("item_path aynı alanı birden fazla kez içeremez.");
            paths.add(path);
        }
        return new PatternExpression(paths, order == 1);
    }

    public List<String> effectivePaths() {
        return ordered ? paths : paths.stream().sorted().toList();
    }

    public List<String> values(JsonNode body, boolean request) {
        List<String> values = new ArrayList<>();
        for (String path : effectivePaths()) {
            JsonNode value = body;
            for (String segment : path.split("\\.")) {
                value = value == null ? null : value.get(segment);
            }
            if (value == null || value.isNull() || value.isMissingNode() || value.isObject() || value.isArray()) {
                throw new ProxyException(request ? HttpStatus.BAD_REQUEST : HttpStatus.BAD_GATEWAY,
                        request ? "REQUEST_PATTERN_MISMATCH" : "RESPONSE_PATTERN_MISMATCH",
                        (request ? "Request" : "Dış servis response") + " body pattern ile uyuşmuyor: '" + path
                                + "' alanı bulunmalı, null olmamalı ve metin, sayı veya boolean değer içermelidir.");
            }
            values.add(value.isString() ? value.asString() : value.toString());
        }
        return List.copyOf(values);
    }

    /** Value tuples follow the original expression order, even when comparison order is normalized. */
    public List<String> expectedValues(String tuple) {
        if (tuple == null) throw configuration("item_path_value null olamaz.");
        List<String> parts = Arrays.asList(tuple.split("\\|", -1));
        if (parts.size() != paths.size()) {
            throw configuration("item_path_value içindeki | ile ayrılan değer sayısı, item_path alan sayısıyla eşleşmelidir.");
        }
        return effectivePaths().stream().map(path -> parts.get(paths.indexOf(path))).toList();
    }

    public static ProxyException configuration(String detail) {
        return new ProxyException(HttpStatus.INTERNAL_SERVER_ERROR, "CACHE_PATTERN_CONFIGURATION_ERROR",
                "Cache pattern tanımı geçersiz. " + detail);
    }
}
