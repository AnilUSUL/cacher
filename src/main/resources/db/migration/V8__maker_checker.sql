-- Exact owner comparisons must also apply to SQL pagination/counts on case-insensitive databases.
ALTER TABLE cache_change ALTER COLUMN actor NVARCHAR(255) COLLATE Latin1_General_100_BIN2 NOT NULL;
ALTER TABLE cache_change ALTER COLUMN actor_issuer VARCHAR(512) COLLATE Latin1_General_100_BIN2 NOT NULL;
ALTER TABLE cache_change ADD
 version BIGINT NOT NULL CONSTRAINT df_cache_change_version DEFAULT 0,
 status VARCHAR(32) NOT NULL CONSTRAINT df_cache_change_status DEFAULT 'DRAFT',
 service_code VARCHAR(64) NULL,
 submitted_at DATETIME2(6) NULL,
 reviewer_subject NVARCHAR(255) NULL,
 reviewer_issuer VARCHAR(512) NULL,
 reviewed_at DATETIME2(6) NULL,
 review_comment NVARCHAR(1000) NULL,
 legacy_applied BIT NOT NULL CONSTRAINT df_cache_change_legacy DEFAULT 0;
GO
-- Previously applied writes remain history; no fictitious checker or approval time is added.
UPDATE cache_change SET status='APPROVED', legacy_applied=1 WHERE applied_at IS NOT NULL;
UPDATE cache_change SET status='EXPIRED' WHERE applied_at IS NULL AND expires_at <= SYSUTCDATETIME();
UPDATE c SET service_code=e.code FROM cache_change c JOIN external_service e ON e.id=c.service_id;
ALTER TABLE cache_change ADD CONSTRAINT ck_cache_change_status
 CHECK (status IN ('DRAFT','PENDING_APPROVAL','APPROVED','REJECTED','STALE','EXPIRED'));
CREATE INDEX ix_cache_change_owner ON cache_change(actor_issuer,actor,created_at DESC,id);
CREATE INDEX ix_cache_change_review ON cache_change(status,submitted_at DESC,id);
