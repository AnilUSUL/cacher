package com.example.cacher.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.Nationalized;

@Entity
@Table(name = "request_key_pattern")
public class RequestKeyPattern {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version @ColumnDefault("0")
    @Column(name = "version", nullable = false)
    private long version;

    @Nationalized @Column(name = "item_path", length = 2048)
    private String itemPath;

    @Column(name = "pattern_order")
    private Integer patternOrder;

    @Column(name = "request_key_pattern_item_type")
    private Integer requestKeyPatternItemType;

    @Column(name = "request_key_pattern_region")
    private Integer requestKeyPatternRegion;

    @Nationalized @Column(name = "xml_namespace", length = 2048)
    private String xmlNamespace;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cache_definition_id", nullable = false)
    private CacheDefinition cacheDefinition;

    protected RequestKeyPattern() {}

    public RequestKeyPattern(CacheDefinition cacheDefinition, String itemPath, Integer patternOrder,
            Integer requestKeyPatternItemType, Integer requestKeyPatternRegion, String xmlNamespace) {
        this.cacheDefinition = cacheDefinition;
        this.itemPath = itemPath;
        this.patternOrder = patternOrder;
        this.requestKeyPatternItemType = requestKeyPatternItemType;
        this.requestKeyPatternRegion = requestKeyPatternRegion;
        this.xmlNamespace = xmlNamespace;
    }

    public Long getId() { return id; }
    public void configure(CacheDefinition definition, String path) { this.cacheDefinition = definition; this.itemPath = path; }
    public long getVersion() { return version; }
    public String getItemPath() { return itemPath; }
    public Integer getPatternOrder() { return patternOrder; }
    public void setPatternOrder(Integer patternOrder) { this.patternOrder = patternOrder; }
    public Integer getRequestKeyPatternItemType() { return requestKeyPatternItemType; }
    public Integer getRequestKeyPatternRegion() { return requestKeyPatternRegion; }
    public String getXmlNamespace() { return xmlNamespace; }
    public CacheDefinition getCacheDefinition() { return cacheDefinition; }
}
