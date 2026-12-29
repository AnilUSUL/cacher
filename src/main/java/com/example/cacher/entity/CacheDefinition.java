package com.example.cacher.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.Nationalized;

@Entity
@Table(name = "cache_definition")
public class CacheDefinition {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version @ColumnDefault("0")
    @Column(name = "version", nullable = false)
    private long version;

    @Nationalized @Column(name = "description", columnDefinition = "nvarchar(max)")
    private String description;

    @Nationalized @Column(name = "name", length = 200)
    private String name;

    @Column(name = "patterns_ordered")
    private Integer patternsOrdered;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "service_usage_id", nullable = false)
    private ServiceUsage serviceUsage;

    protected CacheDefinition() {}

    public CacheDefinition(ServiceUsage serviceUsage, String name, String description, Integer patternsOrdered) {
        this.serviceUsage = serviceUsage;
        this.name = name;
        this.description = description;
        this.patternsOrdered = patternsOrdered;
    }

    public Long getId() { return id; }
    public long getVersion() { return version; }
    public String getDescription() { return description; }
    public String getName() { return name; }
    public Integer getPatternsOrdered() { return patternsOrdered; }
    public ServiceUsage getServiceUsage() { return serviceUsage; }
}
