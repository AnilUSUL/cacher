package com.example.cacher;
import org.springframework.boot.test.context.SpringBootTest;
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "cacher.cleanup.enabled=false", "cacher.cleanup.batch-size=2", "cacher.cleanup.max-batches-per-usage=2",
    "spring.datasource.url=jdbc:h2:mem:cacher;MODE=MSSQLServer;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000;INIT=SET TIME ZONE 'UTC'",
    "spring.datasource.username=sa", "spring.datasource.password=",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.jpa.hibernate.ddl-auto=create-drop", "spring.flyway.enabled=false"
})
class H2IntegrationTest extends AbstractProxyIntegrationTest {}
