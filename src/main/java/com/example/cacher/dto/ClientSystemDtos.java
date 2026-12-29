package com.example.cacher.dto;

import jakarta.validation.constraints.*;
import java.util.List;

public final class ClientSystemDtos {
    private ClientSystemDtos() {}
    public record Input(@NotBlank @Size(max=64) String code, @NotBlank @Size(max=200) String name,
                        @PositiveOrZero Long version) {
        public Input { code = code == null ? null : code.strip(); name = name == null ? null : name.strip(); }
    }
    public record Row(long id, long version, String code, String name) {}
    public record Listing(List<Row> content, long totalElements, int totalPages, int number) {}
}
