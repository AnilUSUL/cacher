-- Schema only. Local log/cache deletion is an explicit maintenance operation,
-- never something that runs automatically on every database upgrade.
ALTER TABLE cache_change ADD service_usage_id BIGINT NULL, client_code VARCHAR(64) NULL;
CREATE INDEX ix_response_cache_usage ON response_cache(service_usage_id, id);
CREATE INDEX ix_request_log_client_service_date ON request_log(client_system_code, external_service_code, query_date DESC, id DESC);
