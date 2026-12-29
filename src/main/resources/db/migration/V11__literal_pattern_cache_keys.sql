-- V1's generated UNIQUE constraint name varies between databases.
DECLARE @constraintName sysname;
SELECT @constraintName = kc.name
FROM sys.key_constraints kc
JOIN sys.index_columns ic ON ic.object_id = kc.parent_object_id AND ic.index_id = kc.unique_index_id
JOIN sys.columns c ON c.object_id = ic.object_id AND c.column_id = ic.column_id
WHERE kc.parent_object_id = OBJECT_ID(N'dbo.response_cache') AND kc.type = 'UQ' AND c.name = 'cache_key';
IF @constraintName IS NOT NULL
BEGIN
    DECLARE @dropConstraintSql NVARCHAR(MAX) = N'ALTER TABLE dbo.response_cache DROP CONSTRAINT ' + QUOTENAME(@constraintName);
    EXEC(@dropConstraintSql);
END;
GO

-- Literal values can be Unicode and longer than a SHA-256 digest.
ALTER TABLE dbo.response_cache ALTER COLUMN cache_key NVARCHAR(MAX) COLLATE Latin1_General_100_BIN2 NULL;
ALTER TABLE dbo.response_cache ADD key_format VARCHAR(32) NOT NULL
    CONSTRAINT df_response_cache_key_format DEFAULT 'BODY_HASH' WITH VALUES;
GO
ALTER TABLE dbo.response_cache ADD CONSTRAINT ck_response_cache_key_format
    CHECK (key_format IN ('BODY_HASH', 'PATTERN_VALUES'));

-- The existing service row lock serializes cache lookup/write across all its clients.
-- A key is scoped to service + format; it is no longer globally unique.
CREATE INDEX ix_service_usage_external_service ON dbo.service_usage(external_service_id, id);
