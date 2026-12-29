ALTER TABLE agent_conversation DROP CONSTRAINT ck_agent_conversation_domain;
ALTER TABLE agent_conversation ADD CONSTRAINT ck_agent_conversation_domain
    CHECK (domain IN ('GKT', 'CACHE', 'OPERATIONS'));
ALTER TABLE agent_conversation ADD access_scope VARCHAR(128) NULL;
