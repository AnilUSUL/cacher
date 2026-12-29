package com.example.cacher.service;

import com.example.cacher.exception.ProxyException;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;
import java.util.*;

/** Shared literal key algorithm for runtime calls and the test-data generator. */
public final class RequestPatternKey {
    private RequestPatternKey() {}
    public static String generate(List<PatternExpression> expressions, JsonNode body) {
        if (expressions.isEmpty()) throw PatternExpression.configuration("Request pattern tanımı bulunamadı.");
        // Stable expression order across clients, independent of definition/pattern row IDs.
        SortedMap<String, List<String>> components = new TreeMap<>();
        for (var expression : expressions) {
            var selectedValues = expression.values(body, true);
            if (selectedValues.stream().anyMatch(value -> value.contains("|"))) {
                throw new ProxyException(HttpStatus.BAD_REQUEST, "REQUEST_PATTERN_MISMATCH",
                        "Cache anahtarı alanları ayırıcı olarak kullanılan | karakterini içeremez.");
            }
            components.put(String.join("+", expression.effectivePaths()), selectedValues);
        }
        return String.join("|", components.values().stream().flatMap(List::stream).toList());
    }

}
