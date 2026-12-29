ALTER TABLE service_usage DROP COLUMN retention_cycle_period;
CREATE INDEX ix_response_cache_usage_created ON response_cache(service_usage_id, created_at, id);
