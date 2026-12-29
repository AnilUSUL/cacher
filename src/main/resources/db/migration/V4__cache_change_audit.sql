CREATE TABLE cache_change (
 id VARCHAR(36) NOT NULL PRIMARY KEY,
 cache_id BIGINT NOT NULL, cache_version BIGINT NOT NULL, service_id BIGINT NOT NULL,
 actor VARCHAR(100) NOT NULL, reason NVARCHAR(1000) NOT NULL,
 before_content NVARCHAR(MAX), after_content NVARCHAR(MAX), before_content_type VARCHAR(255),
 created_at DATETIME2(6) NOT NULL, expires_at DATETIME2(6) NOT NULL, applied_at DATETIME2(6)
);
CREATE INDEX ix_cache_change_cache ON cache_change(cache_id, created_at);
