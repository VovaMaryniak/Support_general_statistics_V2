package ua.supportstats;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class DatabaseUrlTest {
    @AfterEach
    void clear() {
        System.clearProperty("spring.datasource.url");
        System.clearProperty("spring.datasource.username");
        System.clearProperty("spring.datasource.password");
    }

    @Test
    void convertsRenderStyleUrl() {
        SupportStatsApplication.applyDatabaseUrl("postgresql://stats_user:p%40ss@dpg-abc-a.frankfurt-postgres.render.com/stats_db");
        assertThat(System.getProperty("spring.datasource.url")).isEqualTo("jdbc:postgresql://dpg-abc-a.frankfurt-postgres.render.com/stats_db");
        assertThat(System.getProperty("spring.datasource.username")).isEqualTo("stats_user");
        assertThat(System.getProperty("spring.datasource.password")).isEqualTo("p@ss");
    }

    @Test
    void keepsJdbcUrlUntouched() {
        SupportStatsApplication.applyDatabaseUrl("jdbc:postgresql://db:5432/x");
        assertThat(System.getProperty("spring.datasource.url")).isNull();
    }
}
