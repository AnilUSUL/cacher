-- Existing cache rows contain JSON; preserve their previous response contract.
ALTER TABLE response_cache ADD content_type VARCHAR(255) NULL;
GO
UPDATE response_cache SET content_type = 'application/json;charset=UTF-8';
