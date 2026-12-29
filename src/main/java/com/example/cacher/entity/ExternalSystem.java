package com.example.cacher.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.Nationalized;

@Entity
@Table(name = "external_system")
public class ExternalSystem {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version @ColumnDefault("0")
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "code", length = 64)
    private String code;

    @Nationalized @Column(name = "description", columnDefinition = "nvarchar(max)")
    private String description;

    @Nationalized @Column(name = "name", length = 200)
    private String name;

    protected ExternalSystem() {}

    public ExternalSystem(String code, String name, String description) {
        this.code = code;
        this.name = name;
        this.description = description;
    }

    public Long getId() { return id; }
    public long getVersion() { return version; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public String getDescription() { return description; }
}
