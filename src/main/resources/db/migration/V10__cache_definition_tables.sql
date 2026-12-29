CREATE TABLE external_system (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    version BIGINT NOT NULL CONSTRAINT df_external_system_version DEFAULT 0,
    code VARCHAR(64), description NVARCHAR(MAX), name NVARCHAR(200)
);
-- Multiple legacy systems may have an unknown code. Known codes remain unique.
CREATE UNIQUE INDEX ux_external_system_code ON external_system(code) WHERE code IS NOT NULL;
GO

-- Preserve existing external_system_id values without inventing names/codes.
-- These identity-only definitions can be completed later.
SET IDENTITY_INSERT external_system ON;
INSERT INTO external_system (id)
SELECT DISTINCT external_system_id FROM external_service WHERE external_system_id IS NOT NULL;
SET IDENTITY_INSERT external_system OFF;

ALTER TABLE external_service WITH CHECK ADD CONSTRAINT fk_external_service_system
    FOREIGN KEY (external_system_id) REFERENCES external_system(id);
CREATE INDEX ix_external_service_system ON external_service(external_system_id);

CREATE TABLE cache_definition (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    version BIGINT NOT NULL CONSTRAINT df_cache_definition_version DEFAULT 0,
    description NVARCHAR(MAX), name NVARCHAR(200), patterns_ordered INT,
    service_usage_id BIGINT NOT NULL,
    CONSTRAINT fk_cache_definition_usage FOREIGN KEY (service_usage_id) REFERENCES service_usage(id)
);
CREATE INDEX ix_cache_definition_usage ON cache_definition(service_usage_id);

CREATE TABLE request_key_pattern (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    version BIGINT NOT NULL CONSTRAINT df_request_key_pattern_version DEFAULT 0,
    item_path NVARCHAR(2048), pattern_order INT,
    request_key_pattern_item_type INT, request_key_pattern_region INT,
    xml_namespace NVARCHAR(2048), cache_definition_id BIGINT NOT NULL,
    CONSTRAINT fk_request_key_pattern_definition FOREIGN KEY (cache_definition_id) REFERENCES cache_definition(id)
);
CREATE INDEX ix_request_key_pattern_definition_order ON request_key_pattern(cache_definition_id, pattern_order, id);

CREATE TABLE response_key_pattern (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    version BIGINT NOT NULL CONSTRAINT df_response_key_pattern_version DEFAULT 0,
    item_path NVARCHAR(2048), pattern_order INT,
    cache_definition_id BIGINT NOT NULL, check_item_path_value INT,
    CONSTRAINT fk_response_key_pattern_definition FOREIGN KEY (cache_definition_id) REFERENCES cache_definition(id)
);
CREATE INDEX ix_response_key_pattern_definition_order ON response_key_pattern(cache_definition_id, pattern_order, id);

CREATE TABLE response_item_path_value (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    version BIGINT NOT NULL CONSTRAINT df_response_item_path_value_version DEFAULT 0,
    item_path_value NVARCHAR(MAX), response_key_pattern BIGINT NOT NULL,
    CONSTRAINT fk_response_item_path_value_pattern FOREIGN KEY (response_key_pattern) REFERENCES response_key_pattern(id)
);
CREATE INDEX ix_response_item_path_value_pattern ON response_item_path_value(response_key_pattern);
