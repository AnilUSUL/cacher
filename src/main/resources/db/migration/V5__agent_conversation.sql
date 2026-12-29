CREATE TABLE agent_conversation (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    version BIGINT NOT NULL DEFAULT 0,
    owner_issuer VARCHAR(512) NOT NULL,
    owner_subject NVARCHAR(255) NOT NULL,
    domain VARCHAR(16) NOT NULL,
    history_content NVARCHAR(MAX) NOT NULL,
    created_at DATETIME2(6) NOT NULL,
    updated_at DATETIME2(6) NOT NULL,
    expires_at DATETIME2(6) NOT NULL,
    processing_token VARCHAR(36),
    processing_until DATETIME2(6),
    CONSTRAINT ck_agent_conversation_domain CHECK (domain IN ('GKT', 'CACHE')),
    CONSTRAINT ck_agent_conversation_processing CHECK (
        (processing_token IS NULL AND processing_until IS NULL) OR
        (processing_token IS NOT NULL AND processing_until IS NOT NULL)
    )
);
CREATE INDEX ix_agent_conversation_expiry ON agent_conversation(expires_at);
