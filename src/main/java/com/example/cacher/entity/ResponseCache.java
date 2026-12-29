package com.example.cacher.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.Nationalized;
import java.time.Instant;

@Entity
@Table(name = "response_cache")
public class ResponseCache {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "created_at", columnDefinition = "datetime2(6)")
    private Instant createdAt;

    @Version
    @org.hibernate.annotations.ColumnDefault("0")
    @Column(name = "version", nullable = false)
    private long version;

    @Nationalized
    @Column(name = "cache_key", columnDefinition = "nvarchar(max)")
    private String cacheKey;

    @Nationalized
    @Column(name = "response_content", columnDefinition = "nvarchar(max)")
    private String responseContent;

    @Column(name = "content_type", length = 255)
    private String contentType;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "service_usage_id", nullable = false)
    private ServiceUsage serviceUsage;

    @Column(name = "status")
    private Integer status;

    protected ResponseCache() {}

    public ResponseCache(String key, ServiceUsage usage) {
        this.cacheKey = key;
        this.serviceUsage = usage;
    }

    public void replace(String content, String contentType, Instant createdAt, ServiceUsage usage) {
        this.serviceUsage = usage;
        this.responseContent = content;
        this.contentType = contentType;
        this.createdAt = createdAt;
    }

    public String getContentType() {
        return contentType == null ? "application/json;charset=UTF-8" : contentType;
    }

    public void updateContent(String content, String contentType) {
        this.responseContent = content;
        this.contentType = contentType;
    }

    public Long getId() { return id; }
    public Instant getCreatedAt() { return createdAt; }
    public long getVersion() { return version; }
    public String getCacheKey() { return cacheKey; }
    public String getResponseContent() { return responseContent; }
    public ServiceUsage getServiceUsage() { return serviceUsage; }
    public Integer getStatus() { return status; }
}
