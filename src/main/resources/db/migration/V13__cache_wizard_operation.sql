-- Receipts are saved in the same transaction as the definitions. IDs are historical
-- references, not foreign keys: later definition administration can still delete records.
CREATE TABLE cache_wizard_operation (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    issuer VARCHAR(512) NOT NULL,
    subject VARCHAR(255) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    result_json NVARCHAR(MAX),
    created_at DATETIME2(6) NOT NULL
);
