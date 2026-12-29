-- Preserve historical audit names; legacy previews cannot be claimed by Keycloak subjects.
ALTER TABLE cache_change ALTER COLUMN actor NVARCHAR(255) NOT NULL;
ALTER TABLE cache_change ADD actor_issuer VARCHAR(512) NULL;
GO
UPDATE cache_change SET actor_issuer = 'local-basic';
GO
ALTER TABLE cache_change ALTER COLUMN actor_issuer VARCHAR(512) NOT NULL;
