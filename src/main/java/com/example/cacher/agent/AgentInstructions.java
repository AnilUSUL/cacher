package com.example.cacher.agent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/** Loads the application's fixed instruction resources once, including from an executable JAR. */
@Component
public class AgentInstructions {
    private final String content;

    public AgentInstructions(
            @Value("classpath:agent/AGENTS.md") Resource general,
            @Value("classpath:agent/skills/cache-update/SKILL.md") Resource cacheUpdate) {
        content = read(general) + "\n\n" + read(cacheUpdate);
    }

    public String content() { return content; }

    private static String read(Resource resource) {
        try (var input = resource.getInputStream()) {
            String text = new String(input.readAllBytes(), StandardCharsets.UTF_8).strip();
            if (text.isEmpty()) throw new IllegalStateException("Agent instruction resource is empty: " + resource.getDescription());
            return text;
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read agent instruction resource: " + resource.getDescription(), e);
        }
    }
}
