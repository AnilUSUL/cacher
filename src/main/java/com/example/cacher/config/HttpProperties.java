package com.example.cacher.config;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.AssertTrue;
import java.time.Duration;
@Validated
@ConfigurationProperties("cacher.http")
public record HttpProperties(@NotNull Duration connectTimeout, @NotNull Duration requestTimeout) {
    @AssertTrue(message = "HTTP timeouts must be positive; request timeout must not exceed 30 seconds")
    public boolean isValidTimeouts() {
        return connectTimeout != null && requestTimeout != null && !connectTimeout.isNegative()
            && !connectTimeout.isZero() && !requestTimeout.isNegative() && !requestTimeout.isZero()
            && requestTimeout.compareTo(Duration.ofSeconds(30)) <= 0;
    }
}
