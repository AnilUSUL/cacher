package com.example.cacher.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.Nationalized;

@Entity
@Table(name = "response_key_pattern")
public class ResponseKeyPattern {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version @ColumnDefault("0")
    @Column(name = "version", nullable = false)
    private long version;

    @Nationalized @Column(name = "item_path", length = 2048)
    private String itemPath;

    @Column(name = "pattern_order")
    private Integer patternOrder;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cache_definition_id", nullable = false)
    private CacheDefinition cacheDefinition;

    @Column(name = "check_item_path_value")
    private Integer checkItemPathValue;

    protected ResponseKeyPattern() {}

    public ResponseKeyPattern(CacheDefinition cacheDefinition, String itemPath, Integer patternOrder, Integer checkItemPathValue) {
        this.cacheDefinition = cacheDefinition;
        this.itemPath = itemPath;
        this.patternOrder = patternOrder;
        this.checkItemPathValue = checkItemPathValue;
    }

    public Long getId() { return id; }
    public void configure(CacheDefinition definition, String path) { this.cacheDefinition = definition; this.itemPath = path; }
    public long getVersion() { return version; }
    public String getItemPath() { return itemPath; }
    public Integer getPatternOrder() { return patternOrder; }
    public CacheDefinition getCacheDefinition() { return cacheDefinition; }
    public Integer getCheckItemPathValue() { return checkItemPathValue; }
}
