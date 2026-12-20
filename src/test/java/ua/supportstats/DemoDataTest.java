package ua.supportstats;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import ua.supportstats.domain.AppUser;
import ua.supportstats.repo.InteractionRepository;
import ua.supportstats.service.DemoDataService;
import ua.supportstats.service.UserService;

class DemoDataTest extends IntegrationTestBase {
    @Autowired DemoDataService demo;
    @Autowired UserService users;
    @Autowired InteractionRepository repo;

    @Test
    void demoManagersAreRegisteredUsers() {
        users.create("kateryna.test", "Катерина Вітик", "password123", AppUser.Role.USER);
        users.create("mariia.test", "Марія Пиндик", "password123", AppUser.Role.USER);
        try {
            assertThat(demo.generate(5)).isPositive();
            assertThat(jdbc.queryForList("SELECT DISTINCT u.full_name FROM interactions i JOIN app_users u ON u.id = i.manager_id"
                    + " WHERE i.external_id LIKE 'demo-%'", String.class)).containsExactlyInAnyOrder("Катерина Вітик", "Марія Пиндик");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM interactions WHERE external_id LIKE 'demo-%' AND manager_id IS NULL"
                    + " AND manager <> ''", Integer.class)).isZero();
        } finally {
            jdbc.update("DELETE FROM app_users WHERE username IN ('kateryna.test', 'mariia.test')");
        }
    }

    @Test
    void outdatedDemoIsUpgradedAndLegacyCategoriesRemoved() {
        demo.generate(3);
        assertThat(demo.isOutdated()).isFalse();
        // як після старої версії: інша позначка версії та категорія старого набору
        jdbc.update("UPDATE integration_state SET value = 'old' WHERE name = 'demo_version'");
        jdbc.update("INSERT INTO categories (name, active) VALUES ('Оплата', true)");
        assertThat(demo.isOutdated()).isTrue();
        assertThat(demo.upgrade()).isPositive();
        assertThat(demo.isOutdated()).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM categories WHERE name = 'Оплата'", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM interactions WHERE customer_org LIKE 'КНП%'", Integer.class)).isPositive();
    }
}
