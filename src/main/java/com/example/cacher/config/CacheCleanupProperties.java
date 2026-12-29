package com.example.cacher.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("cacher.cleanup")
public record CacheCleanupProperties(
    @Min(1) @Max(1000) int batchSize,
    @Min(1) @Max(100) int maxBatchesPerUsage
) {}
