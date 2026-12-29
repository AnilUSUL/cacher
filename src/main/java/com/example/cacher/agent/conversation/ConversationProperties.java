package com.example.cacher.agent.conversation;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("cacher.agent.conversation")
public record ConversationProperties(
        @DefaultValue("8h") Duration ttl,
        @DefaultValue("15m") Duration processingTimeout) {
    public ConversationProperties {
        if (ttl == null || ttl.isNegative() || ttl.isZero()
                || processingTimeout == null || processingTimeout.isNegative() || processingTimeout.isZero()) {
            throw new IllegalArgumentException("Sohbet ve işlem süreleri sıfırdan büyük olmalı.");
        }
    }
}
