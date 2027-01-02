package com.example.cacher;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.mssqlserver.MSSQLServerContainer;
import static org.assertj.core.api.Assertions.*;
@Tag("mssql")
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "cacher.cleanup.enabled=false", "cacher.cleanup.batch-size=2", "cacher.cleanup.max-batches-per-usage=2",
    "spring.flyway.enabled=true", "spring.flyway.locations=classpath:db/migration"
})
class MssqlIntegrationTest extends AbstractProxyIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired
    com.example.cacher.agent.conversation.AgentConversationStore conversations;
    @Container static final MSSQLServerContainer db = new MSSQLServerContainer("mcr.microsoft.com/mssql/server:2022-latest").acceptLicense();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", db::getJdbcUrl);
        registry.add("spring.datasource.username", db::getUsername);
        registry.add("spring.datasource.password", db::getPassword);
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(value=com.example.cacher.agent.conversation.ConversationDomain.class, names={"CACHE","OPERATIONS"})
    void conversationMigrationSupportsUnicodeHistoryReservationAndDeletion(com.example.cacher.agent.conversation.ConversationDomain domain) {
        var owner = new com.example.cacher.agent.conversation.ConversationOwner(TestAgentAuthentication.ISSUER, "Türkçe Kullanıcı");
        var conversation = conversations.create(owner, domain);
        try {
            assertThat(jdbc.queryForObject("SELECT domain FROM agent_conversation WHERE id=?", String.class, conversation.id().toString())).isEqualTo(domain.name());
            if (domain == com.example.cacher.agent.conversation.ConversationDomain.OPERATIONS)
                assertThat(jdbc.queryForObject("SELECT access_scope FROM agent_conversation WHERE id=?", String.class, conversation.id().toString()))
                    .isEqualTo("v3:client-cache:read:true;update:true;approve:true;reject:true");
            var turn = conversations.begin(conversation.id(), owner);
            assertThat(turn.history()).isEqualTo("[]");
            conversations.complete(turn, owner, "[{\"role\":\"user\",\"content\":\"Şirket bilgisi\"}]");
            assertThat(jdbc.queryForObject("SELECT history_content FROM agent_conversation WHERE id=?", String.class, conversation.id().toString()))
                    .contains("Şirket bilgisi");
            assertThat(jdbc.queryForObject("SELECT version FROM agent_conversation WHERE id=?", Long.class, conversation.id().toString())).isEqualTo(2L);
            assertThat(jdbc.queryForObject("SELECT processing_token FROM agent_conversation WHERE id=?", String.class, conversation.id().toString())).isNull();
        } finally {
            conversations.delete(conversation.id(), owner);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM agent_conversation WHERE id=?", Integer.class, conversation.id().toString())).isZero();
    }
    @Test void identityMigrationPreservesExistingAuditAndLabelsLegacyOwners() throws Exception {
        // Separate database inside the disposable Testcontainers instance, never the application database.
        try (var connection=java.sql.DriverManager.getConnection(db.getJdbcUrl(),db.getUsername(),db.getPassword());
                var statement=connection.createStatement()) {
            statement.execute("CREATE DATABASE identity_migration");
        }
        String url=db.getJdbcUrl()+";databaseName=identity_migration";
        org.flywaydb.core.Flyway.configure().dataSource(url,db.getUsername(),db.getPassword())
                .locations("classpath:db/migration").target("5").load().migrate();
        try (var connection=java.sql.DriverManager.getConnection(url,db.getUsername(),db.getPassword());
                var statement=connection.createStatement()) {
            statement.executeUpdate("""
                INSERT INTO cache_change(id,cache_id,cache_version,service_id,actor,reason,before_content,after_content,created_at,expires_at)
                VALUES ('legacy',1,0,1,'editor',N'Eski işlem',N'{"before":true}',N'{"after":true}',SYSUTCDATETIME(),DATEADD(MINUTE,15,SYSUTCDATETIME()))
                """);
        }
        try (var connection=java.sql.DriverManager.getConnection(url,db.getUsername(),db.getPassword());
                var statement=connection.createStatement()) {
            statement.executeUpdate("UPDATE cache_change SET applied_at=SYSUTCDATETIME() WHERE id='legacy'");
            statement.executeUpdate("""
                INSERT INTO cache_change(id,cache_id,cache_version,service_id,actor,reason,before_content,after_content,created_at,expires_at)
                VALUES ('expired',2,0,1,'editor','Expired','{}','{}',DATEADD(HOUR,-2,SYSUTCDATETIME()),DATEADD(HOUR,-1,SYSUTCDATETIME()))
                """);
        }
        var result=org.flywaydb.core.Flyway.configure().dataSource(url,db.getUsername(),db.getPassword())
                .locations("classpath:db/migration").load().migrate();
        assertThat(result.migrationsExecuted).isEqualTo(12);
        try (var connection=java.sql.DriverManager.getConnection(url,db.getUsername(),db.getPassword());
                var statement=connection.createStatement();
                var row=statement.executeQuery("SELECT * FROM cache_change ORDER BY id DESC")) {
            assertThat(row.next()).isTrue();
            assertThat(row.getString("actor")).isEqualTo("editor");
            assertThat(row.getString("actor_name")).isEqualTo("editor");
            assertThat(row.getString("actor_issuer")).isEqualTo("local-basic");
            assertThat(row.getString("reason")).isEqualTo("Eski işlem");
            assertThat(row.getString("operation_type")).isEqualTo("CACHE_CONTENT");
            assertThat(row.getString("definition_payload")).isNull();
            assertThat(row.getString("before_content")).isEqualTo("{\"before\":true}");
            assertThat(row.getString("after_content")).isEqualTo("{\"after\":true}");
            assertThat(row.getString("status")).isEqualTo("APPROVED");
            assertThat(row.getBoolean("legacy_applied")).isTrue();
            assertThat(row.getTimestamp("applied_at")).isNotNull();
            assertThat(row.getString("reviewer_subject")).isNull();
            assertThat(row.getString("reviewer_username")).isNull();
            assertThat(row.getTimestamp("reviewed_at")).isNull();
            assertThat(row.next()).isTrue();
            assertThat(row.getString("id")).isEqualTo("expired");
            assertThat(row.getString("status")).isEqualTo("EXPIRED");
            assertThat(row.getBoolean("legacy_applied")).isFalse();
            assertThat(row.next()).isFalse();
        }
    }

    @Test void definitionMigrationPreservesLegacySystemIdsAndCacheData() throws Exception {
        try (var connection=java.sql.DriverManager.getConnection(db.getJdbcUrl(),db.getUsername(),db.getPassword());
                var statement=connection.createStatement()) {
            statement.execute("CREATE DATABASE definition_migration");
        }
        String url=db.getJdbcUrl()+";databaseName=definition_migration";
        org.flywaydb.core.Flyway.configure().dataSource(url,db.getUsername(),db.getPassword())
                .locations("classpath:db/migration").target("9").load().migrate();
        var migrationJdbc = new org.springframework.jdbc.core.JdbcTemplate(
                new org.springframework.jdbc.datasource.DriverManagerDataSource(url,db.getUsername(),db.getPassword()));
        migrationJdbc.update("INSERT INTO client_system(code) VALUES ('ERP')");
        migrationJdbc.update("INSERT INTO external_service(code,external_system_id) VALUES ('GIB',42),('MERSIS',42),('OTHER',84),('UNASSIGNED',NULL)");
        migrationJdbc.update("INSERT INTO service_usage(client_system_id,external_service_id) SELECT c.id,e.id FROM client_system c CROSS JOIN external_service e WHERE e.code='GIB'");
        migrationJdbc.update("INSERT INTO response_cache(cache_key,response_content,service_usage_id) SELECT 'existing',N'{\"ad\":\"Örnek\"}',id FROM service_usage");
        migrationJdbc.update("INSERT INTO request_log(query_date,request_content,response_cache_id) SELECT SYSUTCDATETIME(),N'{\"kimlikNo\":\"123\"}',id FROM response_cache");
        var flyway = org.flywaydb.core.Flyway.configure().dataSource(url,db.getUsername(),db.getPassword())
                .locations("classpath:db/migration").load();
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(8);
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(migrationJdbc.queryForObject("SELECT COUNT(*) FROM cache_wizard_operation", Integer.class)).isZero();
        assertThat(migrationJdbc.queryForObject("SELECT cache_key FROM response_cache", String.class)).isEqualTo("existing");
        assertThat(migrationJdbc.queryForObject("SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME='response_cache' AND COLUMN_NAME='key_format'", Integer.class)).isZero();
        assertThat(migrationJdbc.queryForObject("SELECT CHARACTER_MAXIMUM_LENGTH FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME='response_cache' AND COLUMN_NAME='cache_key'", Integer.class)).isEqualTo(-1);
        assertThat(migrationJdbc.queryForList("SELECT id FROM external_system ORDER BY id", Long.class)).containsExactly(42L,84L);
        assertThat(migrationJdbc.queryForObject("SELECT COUNT(*) FROM external_system WHERE code IS NULL AND name IS NULL AND version=0", Integer.class)).isEqualTo(2);
        assertThat(migrationJdbc.queryForObject("SELECT COUNT(*) FROM external_service WHERE external_system_id=42", Integer.class)).isEqualTo(2);
        assertThat(migrationJdbc.queryForObject("SELECT external_system_id FROM external_service WHERE code='UNASSIGNED'", Long.class)).isNull();
        assertThat(migrationJdbc.queryForObject("SELECT c.response_content FROM request_log l JOIN response_cache c ON c.id=l.response_cache_id", String.class)).isEqualTo("{\"ad\":\"Örnek\"}");
        assertThat(migrationJdbc.queryForObject("SELECT is_not_trusted FROM sys.foreign_keys WHERE name='fk_external_service_system'", Boolean.class)).isFalse();
        assertThatThrownBy(() -> migrationJdbc.update("UPDATE external_service SET external_system_id=999 WHERE code='GIB'"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        migrationJdbc.update("INSERT INTO external_system(code,name) VALUES ('NEW',N'Yeni sistem')");
        assertThat(migrationJdbc.queryForObject("SELECT id FROM external_system WHERE code='NEW'", Long.class)).isGreaterThan(84L);
    }

    @Test void reviewerUsernameMigrationPreservesHistoricalDecisionsWithoutGuessingNames() throws Exception {
        try(var connection=java.sql.DriverManager.getConnection(db.getJdbcUrl(),db.getUsername(),db.getPassword());var statement=connection.createStatement()) {
            statement.execute("CREATE DATABASE reviewer_username_migration");
        }
        String url=db.getJdbcUrl()+";databaseName=reviewer_username_migration";
        org.flywaydb.core.Flyway.configure().dataSource(url,db.getUsername(),db.getPassword())
            .locations("classpath:db/migration").target("14").load().migrate();
        var migrationJdbc=new org.springframework.jdbc.core.JdbcTemplate(new org.springframework.jdbc.datasource.DriverManagerDataSource(url,db.getUsername(),db.getPassword()));
        migrationJdbc.update("""
            INSERT INTO cache_change(id,cache_id,cache_version,service_id,actor,actor_issuer,reason,created_at,expires_at,
                status,version,reviewer_subject,reviewer_issuer,reviewed_at,review_comment)
            VALUES ('historical-decision',1,0,1,'maker','https://identity.example/realms/cacher',N'Geçmiş talep',SYSUTCDATETIME(),DATEADD(MINUTE,15,SYSUTCDATETIME()),
                'APPROVED',7,'a3a24d10-75c0-4244-96be-3469ce73a177','https://identity.example/realms/cacher',SYSUTCDATETIME(),N'İncelendi')
            """);
        var flyway=org.flywaydb.core.Flyway.configure().dataSource(url,db.getUsername(),db.getPassword()).locations("classpath:db/migration").load();
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(3);
        var row=migrationJdbc.queryForMap("SELECT * FROM cache_change WHERE id='historical-decision'");
        assertThat(row.get("reviewer_username")).isNull();
        assertThat(row.get("reviewer_subject")).isEqualTo("a3a24d10-75c0-4244-96be-3469ce73a177");
        assertThat(row.get("reviewer_issuer")).isEqualTo("https://identity.example/realms/cacher");
        assertThat(row.get("status")).isEqualTo("APPROVED");
        assertThat(((Number)row.get("version")).longValue()).isEqualTo(7);
        assertThat(row.get("review_comment")).isEqualTo("İncelendi");
        assertThat(flyway.migrate().migrationsExecuted).isZero();
    }
    @Test void genericConversationMigrationPreservesHistoryAndInvalidatesRetiredDomainReservations() throws Exception {
        try(var connection=java.sql.DriverManager.getConnection(db.getJdbcUrl(),db.getUsername(),db.getPassword());var statement=connection.createStatement()) {
            statement.execute("CREATE DATABASE generic_conversation_migration");
        }
        String url=db.getJdbcUrl()+";databaseName=generic_conversation_migration";
        org.flywaydb.core.Flyway.configure().dataSource(url,db.getUsername(),db.getPassword())
            .locations("classpath:db/migration").target("15").load().migrate();
        var migrationJdbc=new org.springframework.jdbc.core.JdbcTemplate(new org.springframework.jdbc.datasource.DriverManagerDataSource(url,db.getUsername(),db.getPassword()));
        // Historical database value is intentionally kept here to verify upgrading existing installations.
        migrationJdbc.update("""
            INSERT INTO agent_conversation(id,version,owner_issuer,owner_subject,domain,history_content,
                created_at,updated_at,expires_at,processing_token,processing_until,access_scope)
            VALUES ('retired-conversation',3,'https://identity.example/realms/cacher',N'Kullanıcı','GKT',
                N'[{"role":"user","content":"Şirket kaydını bul"}]',
                SYSUTCDATETIME(),SYSUTCDATETIME(),DATEADD(HOUR,8,SYSUTCDATETIME()),
                'in-flight-turn',DATEADD(MINUTE,15,SYSUTCDATETIME()),'existing-scope')
            """);
        migrationJdbc.update("""
            INSERT INTO agent_conversation(id,version,owner_issuer,owner_subject,domain,history_content,
                created_at,updated_at,expires_at)
            VALUES ('cache-conversation',5,'https://identity.example/realms/cacher','reader','CACHE','[]',
                SYSUTCDATETIME(),SYSUTCDATETIME(),DATEADD(HOUR,8,SYSUTCDATETIME()))
            """);
        var before=migrationJdbc.queryForMap("SELECT * FROM agent_conversation WHERE id='retired-conversation'");
        var flyway=org.flywaydb.core.Flyway.configure().dataSource(url,db.getUsername(),db.getPassword()).locations("classpath:db/migration").load();
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(2);
        var after=migrationJdbc.queryForMap("SELECT * FROM agent_conversation WHERE id='retired-conversation'");
        assertThat(after.get("domain")).isEqualTo("OPERATIONS");
        assertThat(((Number)after.get("version")).longValue()).isEqualTo(4);
        assertThat(after.get("processing_token")).isNull();
        assertThat(after.get("processing_until")).isNull();
        for(String field:java.util.List.of("owner_issuer","owner_subject","history_content","created_at","updated_at","expires_at","access_scope"))
            assertThat(after.get(field)).as(field).isEqualTo(before.get(field));
        assertThat(migrationJdbc.queryForObject("SELECT version FROM agent_conversation WHERE id='cache-conversation'",Long.class)).isEqualTo(5);
        assertThatThrownBy(() -> migrationJdbc.update("UPDATE agent_conversation SET domain='UNSUPPORTED' WHERE id='cache-conversation'"))
            .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(flyway.migrate().migrationsExecuted).isZero();
    }

    @Test void cacheWriteFailureKeepsRequestLog() {
        jdbc.execute("CREATE TRIGGER reject_cache ON response_cache AFTER INSERT AS THROW 51000, 'Test cache write failure', 1;");
        try {
            assertThatThrownBy(() -> proxy.execute("ERP", "GIB", request())).isInstanceOf(org.springframework.dao.DataAccessException.class);
            assertThat(count("request_log")).isEqualTo(1);
            assertThat(count("response_cache")).isZero();
            assertThat(calls.get()).isEqualTo(1);
        } finally { jdbc.execute("DROP TRIGGER reject_cache"); }
    }

    @Test void logLinkFailureRollsBackCacheWriteButPreservesOriginalLog() {
        jdbc.execute("CREATE TRIGGER reject_log_link ON request_log AFTER UPDATE AS THROW 51000, 'Test log update failure', 1;");
        try {
            assertThatThrownBy(() -> proxy.execute("ERP", "GIB", request())).isInstanceOf(org.springframework.dao.DataAccessException.class);
            assertThat(count("request_log")).isEqualTo(1);
            assertThat(count("response_cache")).isZero();
            assertThat(jdbc.queryForObject("SELECT response_cache_id FROM request_log", Long.class)).isNull();
        } finally { jdbc.execute("DROP TRIGGER reject_log_link"); }
    }

    @Test void cleanupFailureRollsBackLogDetachAndCacheDelete() {
        proxy.execute("ERP", "GIB", request());
        long cacheId = jdbc.queryForObject("SELECT id FROM response_cache", Long.class);
        long usageId = jdbc.queryForObject("SELECT service_usage_id FROM response_cache", Long.class);
        jdbc.update("UPDATE response_cache SET created_at = ?", utc(java.time.Instant.now().minusSeconds(61)));
        assertThat(jdbc.queryForObject("SELECT response_cache_id FROM request_log", Long.class)).isEqualTo(cacheId);
        jdbc.execute("CREATE TRIGGER reject_cleanup ON response_cache AFTER DELETE AS THROW 51000, 'Test cleanup failure', 1;");
        try {
            assertThatThrownBy(() -> cleanupBatch.deleteBatch(usageId, java.time.Instant.now()))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
            assertThat(count("response_cache")).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT response_cache_id FROM request_log", Long.class)).isEqualTo(cacheId);
            assertThat(jdbc.queryForObject("SELECT version FROM request_log", Long.class)).isEqualTo(1);
        } finally { jdbc.execute("DROP TRIGGER reject_cleanup"); }
    }
    @Test void auditFailureRollsBackManualCacheUpdate() {
        proxy.execute("ERP","GIB",request());
        long id=jdbc.queryForObject("SELECT id FROM response_cache",Long.class);
        var before=editor.get(id);
        var p=editor.preview(id,before.version(),"{}","Test","editor");
        var pending=changeRequests.submit(p.id());
        TestAgentAuthentication.all("checker");
        jdbc.execute("CREATE TRIGGER reject_audit ON cache_change AFTER UPDATE AS THROW 51000, 'Test audit failure', 1;");
        try {
            assertThatThrownBy(()->changeRequests.approve(p.id(),pending.request().version(),null)).isInstanceOf(org.springframework.dao.DataAccessException.class);
            assertThat(editor.get(id).content()).isEqualTo(before.content());
            assertThat(editor.get(id).version()).isEqualTo(before.version());
            assertThat(jdbc.queryForObject("SELECT status FROM cache_change WHERE id=?",String.class,p.id())).isEqualTo("PENDING_APPROVAL");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cache_change WHERE applied_at IS NOT NULL",Integer.class)).isZero();
        } finally { jdbc.execute("DROP TRIGGER reject_audit"); }
    }

}
