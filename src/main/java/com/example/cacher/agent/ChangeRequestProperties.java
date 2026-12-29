package com.example.cacher.agent;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("cacher.agent")
public record ChangeRequestProperties(Duration approvalTtl) {
    public ChangeRequestProperties {
        if (approvalTtl == null) approvalTtl=Duration.ofHours(24);
        if (approvalTtl.isNegative() || approvalTtl.isZero() || approvalTtl.compareTo(Duration.ofDays(30))>0)
            throw new IllegalArgumentException("cacher.agent.approval-ttl must be positive and at most 30 days");
    }
}
