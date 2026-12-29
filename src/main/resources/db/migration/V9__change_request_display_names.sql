-- Names are audit snapshots; identity checks continue to use issuer + subject.
ALTER TABLE cache_change ADD actor_name NVARCHAR(255) COLLATE Latin1_General_100_BIN2 NULL, service_name NVARCHAR(200) NULL;
GO
-- Historical usernames cannot be inferred from Keycloak subjects. Retain the known identity.
UPDATE cache_change SET actor_name=actor;
UPDATE c SET service_name=NULLIF(LTRIM(RTRIM(e.name)),N'')
FROM cache_change c JOIN external_service e ON e.id=c.service_id;
