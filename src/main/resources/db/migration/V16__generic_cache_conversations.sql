-- Normalize retired conversation domains before the application reads its enum.
-- Preserve ownership, history and expiry; invalidate any in-flight completion.
ALTER TABLE agent_conversation DROP CONSTRAINT ck_agent_conversation_domain;

UPDATE agent_conversation
SET domain = 'OPERATIONS', version = version + 1,
    processing_token = NULL, processing_until = NULL
WHERE domain NOT IN ('CACHE', 'OPERATIONS');

ALTER TABLE agent_conversation ADD CONSTRAINT ck_agent_conversation_domain
    CHECK (domain IN ('CACHE', 'OPERATIONS'));
