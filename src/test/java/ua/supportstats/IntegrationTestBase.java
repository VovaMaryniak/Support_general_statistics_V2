package ua.supportstats;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@Import(TestcontainersConfig.class)
@TestPropertySource(properties = {"app.admin.password=test-admin-pass", "spring.task.scheduling.enabled=false"})
public abstract class IntegrationTestBase {
    @Autowired
    protected JdbcTemplate jdbc;

    @BeforeEach
    void cleanDb() {
        jdbc.execute("TRUNCATE ba_requests, interactions, sync_log, improvement_ideas, categories RESTART IDENTITY CASCADE");
    }
}
