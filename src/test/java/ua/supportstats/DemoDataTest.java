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
            assertThat(repo.distinctManagers()).containsExactlyInAnyOrder("Катерина Вітик", "Марія Пиндик");
        } finally {
            jdbc.update("DELETE FROM app_users WHERE username IN ('kateryna.test', 'mariia.test')");
        }
    }
}
