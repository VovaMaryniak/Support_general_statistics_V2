package ua.supportstats;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@Import(TestcontainersConfig.class)
@TestPropertySource(properties = {"app.admin.password=test-admin-pass", "spring.task.scheduling.enabled=false",
        "app.viber.enabled=true", "app.viber.auth-token=viber-test-token",
        "app.whatsapp.enabled=true", "app.whatsapp.verify-token=wa-verify", "app.whatsapp.app-secret=wa-secret",
        "app.telegram.staff-usernames=olena_support", "app.outlook.mailboxes=support@firma.ua",
        "app.outlook.staff-domains=firma.ua", "app.cache-seconds=0"})
public abstract class IntegrationTestBase {
    @Autowired
    protected JdbcTemplate jdbc;

    @BeforeEach
    void cleanDb() {
        jdbc.execute("TRUNCATE integration_state, ba_requests, interactions, sync_log, improvement_ideas, categories RESTART IDENTITY CASCADE");
    }
}
