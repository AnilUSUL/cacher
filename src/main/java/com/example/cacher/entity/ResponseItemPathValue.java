package com.example.cacher.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.Nationalized;

@Entity
@Table(name = "response_item_path_value")
public class ResponseItemPathValue {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version @ColumnDefault("0")
    @Column(name = "version", nullable = false)
    private long version;

    @Nationalized @Column(name = "item_path_value", columnDefinition = "nvarchar(max)")
    private String itemPathValue;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "response_key_pattern", nullable = false)
    private ResponseKeyPattern responseKeyPattern;

    protected ResponseItemPathValue() {}

    public ResponseItemPathValue(ResponseKeyPattern responseKeyPattern, String itemPathValue) {
        this.responseKeyPattern = responseKeyPattern;
        this.itemPathValue = itemPathValue;
    }

    public Long getId() { return id; }
    public long getVersion() { return version; }
    public String getItemPathValue() { return itemPathValue; }
    public ResponseKeyPattern getResponseKeyPattern() { return responseKeyPattern; }
}
