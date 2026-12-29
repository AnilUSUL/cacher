package com.example.cacher;

import com.example.cacher.exception.ProxyException;
import com.example.cacher.service.*;
import com.example.cacher.service.CachePatternService.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

class CachePatternServiceTest {
    private final JsonMapper mapper = new JsonMapper();
    private final CachePatternService service = new CachePatternService(mock(), mock(), mock(), mock(), mapper);
    private Rules requestRules(String expression, int order) {
        return new Rules(List.of(PatternExpression.compile(expression, order)), List.of());
    }
    private String key(String expression, int order, String body) {
        return service.key(requestRules(expression, order), mapper.readTree(body));
    }
    private Rules responseRules(String expression, int order, String... alternatives) {
        var compiled = PatternExpression.compile(expression, order);
        return new Rules(List.of(), List.of(new ResponseRule(compiled,
                Arrays.stream(alternatives).map(compiled::expectedValues).toList())));
    }

    @Test void onlySelectedFieldsAffectKey() {
        String body = "{\"kimlikTipi\":6,\"kimlikNo\":\"12300098706\",\"extra\":1}";
        assertThat(key("kimlikTipi + kimlikNo", 1, body))
                .isEqualTo("6|12300098706")
                .isEqualTo(key(" kimlikTipi+ $.kimlikNo ", 1, body.replace("\"extra\":1", "\"extra\":2")))
                .isNotEqualTo(key("kimlikTipi + kimlikNo", 1, body.replace("12300098706", "12300098707")))
                .isNotEqualTo(key("kimlikTipi + kimlikNo", 1, body.replace(":6", ":7")));
    }
    @Test void flagControlsExpressionOrderNotJsonPropertyOrder() {
        String body = "{\"a\":1,\"b\":2}";
        assertThat(key("a+b", 1, body)).isNotEqualTo(key("b+a", 1, body));
        assertThat(key("a+b", 0, body)).isEqualTo(key("b+a", 0, body));
        assertThat(key("b+a", 1, body)).isEqualTo(key("b+a", 1, "{\"b\":2,\"a\":1}"));
    }
    @Test void separatorsInsideValuesCannotCauseKeyCollisions() {
        for (String body : List.of("{\"a\":\"x|y\",\"b\":\"z\"}", "{\"a\":\"x\",\"b\":\"y|z\"}")) {
            assertThatThrownBy(() -> key("a+b", 1, body)).isInstanceOfSatisfying(ProxyException.class,
                    ex -> assertThat(ex.getCode()).isEqualTo("REQUEST_PATTERN_MISMATCH"));
        }
    }
    @Test void nestedPathsAndScalarValuesAreSupported() {
        var expression = PatternExpression.compile("$.query.kimlikNo + active + number", 1);
        assertThat(expression.values(mapper.readTree("{\"query\":{\"kimlikNo\":\"001\"},\"active\":false,\"number\":6}"), true))
                .containsExactly("001", "false", "6");
    }
    @Test void invalidRequestFieldsGiveActionable400WithoutEchoingValues() {
        for (String body : List.of("{}", "{\"a\":null}", "{\"a\":[]}", "{\"a\":{}}")) {
            assertThatThrownBy(() -> key("a", 1, body)).isInstanceOfSatisfying(ProxyException.class, ex -> {
                assertThat(ex.getStatus().value()).isEqualTo(400);
                assertThat(ex.getCode()).isEqualTo("REQUEST_PATTERN_MISMATCH");
                assertThat(ex.getMessage()).contains("'a'");
            });
        }
    }
    @Test void invalidConfigurationIsRejected() {
        for (String expression : List.of("", "a+", "+a", "a++b", "a+a", "$.items[*].id", "a()")) {
            assertThatThrownBy(() -> PatternExpression.compile(expression, 1))
                    .isInstanceOfSatisfying(ProxyException.class, ex ->
                            assertThat(ex.getCode()).isEqualTo("CACHE_PATTERN_CONFIGURATION_ERROR"));
        }
        for (Integer order : Arrays.asList(null, -1, 2)) {
            assertThatThrownBy(() -> PatternExpression.compile("a", order)).isInstanceOf(ProxyException.class);
        }
        assertThatThrownBy(() -> responseRules("a+b", 1, "only-one-value")).isInstanceOf(ProxyException.class);
    }
    @Test void responseTuplesAreAlternativesAndFieldAssociationsSurviveSorting() {
        var rules = responseRules("islemSonucu + kod", 1, "BAŞARILI|00", "TAMAM|01");
        assertThat(service.accepts(rules, "{\"islemSonucu\":\"BAŞARILI\",\"kod\":\"00\"}")).isTrue();
        assertThat(service.accepts(rules, "{\"islemSonucu\":\"TAMAM\",\"kod\":\"01\"}")).isTrue();
        assertThat(service.accepts(rules, "{\"islemSonucu\":\"BAŞARILI\",\"kod\":\"01\"}")).isFalse();
        var unordered = responseRules("z+a", 0, "Z|A");
        assertThat(service.accepts(unordered, "{\"a\":\"A\",\"z\":\"Z\"}")).isTrue();
        assertThat(service.accepts(unordered, "{\"a\":\"Z\",\"z\":\"A\"}")).isFalse();
    }
    @Test void missingResponseFieldsAndInvalidJsonGive502AndAreNotReusable() {
        var rules = responseRules("islemSonucu", 1, "BAŞARILI");
        for (String content : List.of("{}", "null", "invalid-json", "{\"islemSonucu\":null}")) {
            assertThatThrownBy(() -> service.accepts(rules, content)).isInstanceOfSatisfying(ProxyException.class, ex -> {
                assertThat(ex.getStatus().value()).isEqualTo(502);
                assertThat(ex.getCode()).isEqualTo("RESPONSE_PATTERN_MISMATCH");
            });
            assertThat(service.reusable(rules, content)).isFalse();
        }
    }
    @Test void everyResponsePatternMustMatchAndNoValuesMeansPresenceCheck() {
        var first = responseRules("result", 1, "OK");
        var second = responseRules("code", 1, "00");
        var all = new Rules(List.of(), List.of(first.responses().getFirst(), second.responses().getFirst()));
        assertThat(service.accepts(all, "{\"result\":\"OK\",\"code\":\"01\"}")).isFalse();
        assertThat(service.accepts(responseRules("result", 1), "{\"result\":\"ANY\"}")).isTrue();
    }
    @Test void missingEitherPatternDisablesCacheWithoutFullBodyFallback() {
        var body = mapper.readTree("{\"a\":1}");
        var empty = new Rules(List.of(), List.of());
        assertThat(empty.cacheEnabled()).isFalse();
        assertThat(requestRules("a", 1).cacheEnabled()).isFalse();
        assertThat(responseRules("result", 1).cacheEnabled()).isFalse();
        assertThat(new Rules(requestRules("a", 1).requests(), responseRules("result", 1).responses()).cacheEnabled()).isTrue();
        assertThatThrownBy(() -> service.key(empty, body)).isInstanceOf(ProxyException.class);
        assertThat(service.accepts(empty, "plain text")).isFalse();
    }
}
