package com.example.cacher.entity;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

/** Field names and types match the two @Id fields in RequestLog. */
public class RequestLogId implements Serializable {
    private Long id;
    private Instant queryDate;

    public RequestLogId() {}
    public RequestLogId(Long id, Instant queryDate) { this.id = id; this.queryDate = queryDate; }
    public Long getId() { return id; }
    public Instant getQueryDate() { return queryDate; }
    @Override public boolean equals(Object other) {
        return other instanceof RequestLogId that && Objects.equals(id, that.id) && Objects.equals(queryDate, that.queryDate);
    }
    @Override public int hashCode() { return Objects.hash(id, queryDate); }
}
