package com.example.cacher.agent;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;

/** Provider boundary: normalized message/tool events plus opaque provider history. */
public interface AgentModel {
    JsonNode respond(ArrayNode input, ArrayNode tools);
}
