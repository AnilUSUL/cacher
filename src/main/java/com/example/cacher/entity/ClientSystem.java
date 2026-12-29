package com.example.cacher.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.Nationalized;

@Entity
@Table(name = "client_system")
public class ClientSystem {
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

    protected ClientSystem() {}
    public ClientSystem(String code, String name) { configure(code, name); }
    public void configure(String code, String name) { this.code = code; this.name = name; }

    public Long getId() { return id; }
    public long getVersion() { return version; }
    public String getCode() { return code; }
    public String getDescription() { return description; }
    public String getName() { return name; }
}
