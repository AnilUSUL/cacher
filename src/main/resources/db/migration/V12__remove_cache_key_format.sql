-- Keep migration history intact; only remove the superseded discriminator.
-- Data cleanup is a separate, explicitly requested local operation, not a startup action.
ALTER TABLE dbo.response_cache DROP CONSTRAINT ck_response_cache_key_format;
ALTER TABLE dbo.response_cache DROP CONSTRAINT df_response_cache_key_format;
ALTER TABLE dbo.response_cache DROP COLUMN key_format;
