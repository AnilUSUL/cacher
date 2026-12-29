package com.example.cacher.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.JsonNode;

/** The entire HTTP JSON payload is the external service request body. */
public record ProxyRequest(@NotNull JsonNode body) {
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public ProxyRequest {}
}
