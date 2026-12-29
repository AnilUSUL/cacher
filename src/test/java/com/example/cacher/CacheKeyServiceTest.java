package com.example.cacher;
import com.example.cacher.service.CacheKeyService;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
class CacheKeyServiceTest {
    private final JsonMapper mapper = new JsonMapper();
    private final CacheKeyService service = new CacheKeyService(mapper);
    private String key(String json) { return service.generate(1L, "https://example.test", mapper.readTree(json)); }
    @Test void objectOrderDoesNotChangeKeyButArrayOrderDoes() {
        assertThat(key("{\"b\":2,\"a\":{\"y\":0,\"x\":1}}"))
            .isEqualTo(key("{\"a\":{\"x\":1,\"y\":0},\"b\":2}"));
        assertThat(key("[1,2]")).isNotEqualTo(key("[2,1]"));
        assertThat(key("{\"vkn\":\"123\"}")).isNotEqualTo(key("{\"vkn\":\"456\"}"));
    }
    @Test void serviceAndUrlAreIsolated() {
        var body = mapper.readTree("{}");
        String base = service.generate(1L, "a", body);
        assertThat(base).hasSize(64)
            .isNotEqualTo(service.generate(3L, "a", body))
            .isNotEqualTo(service.generate(2L, "a", body))
            .isNotEqualTo(service.generate(1L, "b", body));
    }
    @Test void allRequestFieldsAffectKeyWithoutRequiringVkn() {
        assertThat(key("{\"customer\":{\"id\":42},\"period\":2026}"))
            .isEqualTo(key("{ \"period\": 2026, \"customer\": {\"id\":42} }"))
            .isNotEqualTo(key("{\"customer\":{\"id\":42},\"period\":2025}"));
        assertThat(key("{\"vkn\":\"1000000015\",\"period\":2026}"))
            .isNotEqualTo(key("{\"vkn\":\"1000000015\",\"period\":2025}"));
    }
}
