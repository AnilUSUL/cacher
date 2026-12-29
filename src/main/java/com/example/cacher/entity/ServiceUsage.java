package com.example.cacher.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.Nationalized;
import java.time.Instant;
import java.time.LocalTime;

@Entity
@Table(name = "service_usage")
public class ServiceUsage {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version
    @org.hibernate.annotations.ColumnDefault("0")
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "request_content_logged")
    private Integer requestContentLogged;

    @Column(name = "retention_interval_duration")
    private Long retentionIntervalDuration;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "client_system_id", nullable = false)
    private ClientSystem clientSystem;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "external_service_id", nullable = false)
    private ExternalService externalService;

    @Column(name = "effective_date", columnDefinition = "datetime2(6)")
    private Instant effectiveDate;

    @Column(name = "end_date", columnDefinition = "datetime2(6)")
    private Instant endDate;

    @Column(name = "status")
    private Integer status;

    @Column(name = "`hour`", columnDefinition = "time(6)")
    private LocalTime hour;

    @Column(name = "connect_timeout")
    private Integer connectTimeout;

    @Column(name = "socket_timeout")
    private Integer socketTimeout;

    protected ServiceUsage() {}

    public ServiceUsage(ClientSystem client, ExternalService service, long retention, Integer connect, Integer socket) {
        configure(client, service, retention, connect, socket);
    }

    public void configure(ClientSystem client, ExternalService service, long retention, Integer connect, Integer socket) {
        clientSystem = client; externalService = service; retentionIntervalDuration = retention;
        connectTimeout = connect; socketTimeout = socket;
    }


    public Long getId() { return id; }
    public long getVersion() { return version; }
    public Integer getRequestContentLogged() { return requestContentLogged; }
    public Long getRetentionIntervalDuration() { return retentionIntervalDuration; }
    public ClientSystem getClientSystem() { return clientSystem; }
    public ExternalService getExternalService() { return externalService; }
    public Instant getEffectiveDate() { return effectiveDate; }
    public Instant getEndDate() { return endDate; }
    public Integer getStatus() { return status; }
    public LocalTime getHour() { return hour; }
    public Integer getConnectTimeout() { return connectTimeout; }
    public Integer getSocketTimeout() { return socketTimeout; }
}
