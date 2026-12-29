package com.example.cacher.dto;

import jakarta.validation.constraints.*;
import java.util.List;

public final class ExternalServiceDtos {
    private ExternalServiceDtos() {}
    public record Input(@NotBlank @Size(max=64) String code, @NotBlank @Size(max=200) String name,
                        @NotBlank @Size(max=2048) String url, @PositiveOrZero Long version) {
        public Input { code = code == null ? null : code.strip(); name = name == null ? null : name.strip(); url = url == null ? null : url.strip(); }
    }
    public record Row(long id, long version, String code, String name, String url) {}
    public record Listing(List<Row> content, long totalElements, int totalPages, int number) {}
}
