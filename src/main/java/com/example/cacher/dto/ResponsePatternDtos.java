package com.example.cacher.dto;

import jakarta.validation.constraints.*;
import java.util.List;

public final class ResponsePatternDtos {
    private ResponsePatternDtos() {}
    public record Input(@NotNull @Positive Long clientId, @NotNull @Positive Long externalServiceId,
                        @NotBlank @Size(max=2048) String itemPath, @NotNull List<@NotNull String> itemPathValues, @PositiveOrZero Long version) {
        public Input { itemPath = itemPath == null ? null : itemPath.strip(); }
    }
    public record Row(long id, long version, ServiceUsageDtos.Option client, ServiceUsageDtos.Option externalService, String itemPath, List<String> itemPathValues) {}
    public record Listing(List<Row> content, long totalElements, int totalPages, int number) {}
}
