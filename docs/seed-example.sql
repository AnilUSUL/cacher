-- Local service/client definitions only; no request or cache rows are inserted.
-- Local mock endpoints; start with docker compose up -d --build --wait mock-services.
SET NOCOUNT ON;
SET XACT_ABORT ON;
BEGIN TRANSACTION;
DECLARE @clients TABLE (code VARCHAR(64), name NVARCHAR(200));
INSERT INTO @clients VALUES ('ERP',N'ERP Sistemi'),('CRM',N'Müşteri İlişkileri Sistemi'),('PORTAL',N'Müşteri Portalı');
INSERT INTO client_system(code,name,description)
SELECT c.code,c.name,N'Yerel geliştirme istemcisi.' FROM @clients c
WHERE NOT EXISTS (SELECT 1 FROM client_system x WHERE x.code=c.code);

DECLARE @services TABLE (code VARCHAR(64), name NVARCHAR(200), url VARCHAR(2048));
INSERT INTO @services VALUES
 ('GIB',N'GİB Sorgulama','http://localhost:9090/gib/query'),
 ('MERSIS',N'MERSİS Sorgulama','http://localhost:9090/mersis/query');
INSERT INTO external_service(code,name,url,description)
SELECT s.code,s.name,s.url,N'Yerel mock servisi.' FROM @services s
WHERE NOT EXISTS (SELECT 1 FROM external_service e WHERE e.code=s.code);

-- Upgrade only old placeholders; preserve explicitly configured URLs.
UPDATE e SET url=s.url, version=e.version+1, description=N'Yerel mock servisi.'
FROM external_service e JOIN @services s ON s.code=e.code
WHERE (e.code='GIB' AND e.url='https://gib.example.invalid/query')
   OR (e.code='MERSIS' AND e.url='https://mersis.example.invalid/query');

INSERT INTO service_usage(client_system_id,external_service_id,request_content_logged,
 retention_interval_duration,effective_date,status,connect_timeout,socket_timeout)
SELECT c.id,e.id,1,86400,DATEADD(day,-1,SYSUTCDATETIME()),1,5000,20000
FROM client_system c JOIN @clients d ON d.code=c.code
CROSS JOIN external_service e JOIN @services s ON s.code=e.code
WHERE NOT EXISTS (SELECT 1 FROM service_usage u WHERE u.client_system_id=c.id AND u.external_service_id=e.id);
COMMIT TRANSACTION;
SELECT c.code AS client_code,e.code AS service_code,u.retention_interval_duration AS ttl_seconds
FROM service_usage u JOIN client_system c ON c.id=u.client_system_id
JOIN external_service e ON e.id=u.external_service_id
WHERE c.code IN ('ERP','CRM','PORTAL') AND e.code IN ('GIB','MERSIS')
ORDER BY c.code,e.code;
