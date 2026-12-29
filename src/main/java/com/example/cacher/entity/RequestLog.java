package com.example.cacher.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.Nationalized;
import java.time.Instant;
import java.time.LocalTime;

@Entity
@Table(name = "request_log")
@IdClass(RequestLogId.class)
public class RequestLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Id
    @Column(name = "query_date", columnDefinition = "datetime2(6)")
    private Instant queryDate;

    @Version
    @org.hibernate.annotations.ColumnDefault("0")
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "client_system_code", length = 64)
    private String clientSystemCode;

    @Column(name = "external_service_code", length = 64)
    private String externalServiceCode;

    @Column(name = "query_result_date", columnDefinition = "datetime2(6)")
    private Instant queryResultDate;

    @Column(name = "query_result_type")
    private Integer queryResultType;

    @Nationalized
    @Column(name = "request_content", columnDefinition = "nvarchar(max)")
    private String requestContent;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "response_cache_id")
    private ResponseCache responseCache;

    @Column(name = "status")
    private Integer status;

    @Column(name = "server_name", length = 255)
    private String serverName;

    @Column(name = "request_id", length = 255)
    private String requestId;

    @Nationalized
    @Column(name = "header_value", columnDefinition = "nvarchar(max)")
    private String headerValue;

    protected RequestLog() {}

    public RequestLog(Instant queryDate, String content, String clientCode, String serviceCode) {
        this.queryDate = queryDate;
        this.requestContent = content;
        this.clientSystemCode = clientCode;
        this.externalServiceCode = serviceCode;
    }

    public void linkResponse(ResponseCache responseCache, Instant completedAt) {
        this.responseCache = responseCache;
        this.queryResultDate = completedAt;
    }

    public Long getId() { return id; }
    public Instant getQueryDate() { return queryDate; }
    public long getVersion() { return version; }
    public String getClientSystemCode() { return clientSystemCode; }
    public String getExternalServiceCode() { return externalServiceCode; }
    public Instant getQueryResultDate() { return queryResultDate; }
    public Integer getQueryResultType() { return queryResultType; }
    public String getRequestContent() { return requestContent; }
    public ResponseCache getResponseCache() { return responseCache; }
    public Integer getStatus() { return status; }
    public String getServerName() { return serverName; }
    public String getRequestId() { return requestId; }
    public String getHeaderValue() { return headerValue; }
}
