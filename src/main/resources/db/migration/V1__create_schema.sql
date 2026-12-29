CREATE TABLE client_system (
 id BIGINT IDENTITY(1,1) PRIMARY KEY, version BIGINT NOT NULL DEFAULT 0,
 code VARCHAR(64) UNIQUE, description NVARCHAR(MAX), name NVARCHAR(200)
);
CREATE TABLE external_service (
 id BIGINT IDENTITY(1,1) PRIMARY KEY, version BIGINT NOT NULL DEFAULT 0,
 code VARCHAR(64) UNIQUE, description NVARCHAR(MAX), name NVARCHAR(200),
 url VARCHAR(2048), external_system_id BIGINT, service_type INT, soap_action VARCHAR(2048)
);
CREATE TABLE service_usage (
 id BIGINT IDENTITY(1,1) PRIMARY KEY, version BIGINT NOT NULL DEFAULT 0,
 request_content_logged INT, retention_interval_duration BIGINT,
 client_system_id BIGINT NOT NULL REFERENCES client_system(id),
 external_service_id BIGINT NOT NULL REFERENCES external_service(id),
 effective_date DATETIME2(6), end_date DATETIME2(6), status INT,
 retention_cycle_period INT, [hour] TIME(6), connect_timeout INT, socket_timeout INT
);
CREATE INDEX ix_service_usage_lookup ON service_usage(client_system_id, external_service_id);
CREATE TABLE response_cache (
 id BIGINT IDENTITY(1,1) PRIMARY KEY, created_at DATETIME2(6), version BIGINT NOT NULL DEFAULT 0,
 cache_key VARCHAR(64) UNIQUE, response_content NVARCHAR(MAX),
 service_usage_id BIGINT NOT NULL REFERENCES service_usage(id), status INT
);
CREATE TABLE request_log (
 id BIGINT IDENTITY(1,1) NOT NULL, query_date DATETIME2(6) NOT NULL, version BIGINT NOT NULL DEFAULT 0,
 client_system_code VARCHAR(64), external_service_code VARCHAR(64),
 query_result_date DATETIME2(6), query_result_type INT, request_content NVARCHAR(MAX),
 response_cache_id BIGINT REFERENCES response_cache(id), status INT, server_name VARCHAR(255),
 request_id VARCHAR(255), header_value NVARCHAR(MAX),
 CONSTRAINT pk_request_log PRIMARY KEY(id, query_date)
);
CREATE INDEX ix_request_log_query_date ON request_log(query_date);
CREATE INDEX ix_request_log_cache ON request_log(response_cache_id);
