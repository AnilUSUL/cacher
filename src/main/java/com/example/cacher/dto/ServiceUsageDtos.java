package com.example.cacher.dto;

import jakarta.validation.constraints.*;
import java.util.List;

public final class ServiceUsageDtos {
    private ServiceUsageDtos() {}
    public record Input(@NotNull @Positive Long clientId, @NotNull @Positive Long externalServiceId,
            @NotNull @Min(0) @Max(3153600000L) Long cacheSeconds,
            @Min(0) Integer connectTimeout, @Min(0) Integer socketTimeout,
            @PositiveOrZero Long version) {}
    public record Option(long id, String code, String name) {}
    public record Options(List<Option> clients, List<Option> externalServices) {}
    public record Row(long id, long version, Option client, Option externalService,
            Long cacheSeconds, Integer connectTimeout, Integer socketTimeout) {}
    public record Listing(List<Row> content, long totalElements, int totalPages, int number) {}
}
