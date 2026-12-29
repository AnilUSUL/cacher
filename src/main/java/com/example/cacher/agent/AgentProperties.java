package com.example.cacher.agent;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("cacher.agent")
public record AgentProperties(boolean enabled, String apiKey, String model) {}
