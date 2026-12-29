package com.example.cacher.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.Nationalized;

@Entity
@Table(name = "external_service")
public class ExternalService {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version
    @org.hibernate.annotations.ColumnDefault("0")
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "code", length = 64)
    private String code;

    @Nationalized
    @Column(name = "description", columnDefinition = "nvarchar(max)")
    private String description;

    @Nationalized
    @Column(name = "name", length = 200)
    private String name;

    @Column(name = "url", length = 2048)
    private String url;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "external_system_id")
    private ExternalSystem externalSystem;

    @Column(name = "service_type")
    private Integer serviceType;

    @Column(name = "soap_action", length = 2048)
    private String soapAction;

    protected ExternalService() {}
    public ExternalService(String code, String name, String url) { configure(code, name, url); }
    public void configure(String code, String name, String url) { this.code = code; this.name = name; this.url = url; }

    public Long getId() { return id; }
    public long getVersion() { return version; }
    public String getCode() { return code; }
    public String getDescription() { return description; }
    public String getName() { return name; }
    public String getUrl() { return url; }
    public Long getExternalSystemId() { return externalSystem == null ? null : externalSystem.getId(); }
    public ExternalSystem getExternalSystem() { return externalSystem; }
    public void setExternalSystem(ExternalSystem externalSystem) { this.externalSystem = externalSystem; }
    public Integer getServiceType() { return serviceType; }
    public String getSoapAction() { return soapAction; }
}
