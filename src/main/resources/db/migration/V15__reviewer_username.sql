-- Keep the username at decision time; ownership checks still use issuer + subject.
-- Existing reviewer subjects cannot be used to infer historical usernames.
ALTER TABLE cache_change ADD reviewer_username NVARCHAR(255) NULL;
