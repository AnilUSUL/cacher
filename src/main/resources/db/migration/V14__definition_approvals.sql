-- Definition requests share the durable maker-checker audit, but have no cache row.
DROP INDEX ix_cache_change_cache ON cache_change;
ALTER TABLE cache_change ALTER COLUMN cache_id BIGINT NULL;
ALTER TABLE cache_change ALTER COLUMN service_id BIGINT NULL;
CREATE INDEX ix_cache_change_cache ON cache_change(cache_id, created_at);
ALTER TABLE cache_change ADD
 operation_type VARCHAR(40) NOT NULL CONSTRAINT df_cache_change_operation_type DEFAULT 'CACHE_CONTENT',
 definition_payload NVARCHAR(MAX) NULL;
GO
ALTER TABLE cache_change ADD CONSTRAINT ck_cache_change_operation_type CHECK
 (operation_type IN ('CACHE_CONTENT','CLIENT_DEFINITION','EXTERNAL_SERVICE_DEFINITION','STALENESS_DEFINITION','REQUEST_TEMPLATE','RESPONSE_TEMPLATE','CACHE_WIZARD'));
ALTER TABLE cache_change ADD CONSTRAINT ck_cache_change_target CHECK
 ((operation_type='CACHE_CONTENT' AND cache_id IS NOT NULL AND service_id IS NOT NULL AND definition_payload IS NULL)
 OR (operation_type<>'CACHE_CONTENT' AND cache_id IS NULL AND definition_payload IS NOT NULL));
CREATE INDEX ix_cache_change_operation_type ON cache_change(operation_type,submitted_at DESC,id);
