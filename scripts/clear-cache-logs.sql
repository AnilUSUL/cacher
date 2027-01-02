-- Explicit maintenance only. Run with cache writers stopped.
-- Retain approval/audit history, definitions and identity sequences.
SET NOCOUNT ON;
SET XACT_ABORT ON;
BEGIN TRANSACTION;
UPDATE cache_change SET status='STALE',version=version+1
WHERE operation_type='CACHE_CONTENT' AND status IN ('DRAFT','PENDING_APPROVAL');
DELETE FROM request_log WITH (TABLOCKX);
DELETE FROM response_cache WITH (TABLOCKX);
COMMIT TRANSACTION;
SELECT 'request_log' AS table_name, COUNT_BIG(*) AS remaining_rows FROM request_log
UNION ALL SELECT 'response_cache', COUNT_BIG(*) FROM response_cache;
