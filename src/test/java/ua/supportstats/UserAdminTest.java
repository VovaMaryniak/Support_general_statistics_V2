package ua.supportstats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

import ua.supportstats.domain.AppUser;
import ua.supportstats.repo.AppUserRepository;
import ua.supportstats.service.UserService;

@AutoConfigureMockMvc
class UserAdminTest extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired UserService users;
    @Autowired AppUserRepository repo;

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM ba_requests");
        jdbc.update("DELETE FROM app_users WHERE username IN ('olena', 'olena.koval', 'boss2', 'taken')");
        jdbc.update("UPDATE app_users SET username = 'admin' WHERE username = 'chief'");
    }

    MockHttpSession login(String u, String p) throws Exception {
        MockHttpSession s = new MockHttpSession();
        mvc.perform(post("/login").session(s).with(csrf()).param("username", u).param("password", p))
                .andExpect(redirectedUrl("/"));
        return s;
    }

    @Test
    void adminChangesLoginAndPassword() throws Exception {
        AppUser u = users.create("olena", "Олена Коваль", "password123", AppUser.Role.USER);
        users.create("taken", "", "password123", AppUser.Role.USER);
        var admin = user("admin").roles("ADMIN");
        MockHttpSession olenaSession = login("olena", "password123");
        mvc.perform(get("/").session(olenaSession)).andExpect(status().isOk());

        // зайнятий логін
        mvc.perform(post("/users/" + u.getId()).with(admin).with(csrf())
                        .param("username", "TAKEN").param("fullName", "Олена Коваль").param("role", "USER").param("enabled", "true"))
                .andExpect(flash().attribute("error", containsString("зайнятий")));

        // зміна логіна
        mvc.perform(post("/users/" + u.getId()).with(admin).with(csrf())
                        .param("username", "olena.koval").param("fullName", "Олена Коваль").param("role", "USER").param("enabled", "true"))
                .andExpect(flash().attribute("success", "Зміни збережено"));
        assertThat(repo.findById(u.getId()).orElseThrow().getUsername()).isEqualTo("olena.koval");
        // стара сесія Олени завершена
        mvc.perform(get("/").session(olenaSession)).andExpect(redirectedUrl("/login?expired"));
        mvc.perform(post("/login").with(csrf()).param("username", "olena").param("password", "password123"))
                .andExpect(redirectedUrl("/login?error"));
        login("olena.koval", "password123");

        // пароль: не збігається / закороткий / успіх
        mvc.perform(post("/users/" + u.getId() + "/password").with(admin).with(csrf())
                        .param("password", "newpass123").param("passwordConfirm", "other12345"))
                .andExpect(flash().attribute("error", "Паролі не збігаються"));
        mvc.perform(post("/users/" + u.getId() + "/password").with(admin).with(csrf())
                        .param("password", "short").param("passwordConfirm", "short"))
                .andExpect(flash().attribute("error", containsString("8")));
        mvc.perform(post("/users/" + u.getId() + "/password").with(admin).with(csrf())
                        .param("password", "newpass123").param("passwordConfirm", "newpass123"))
                .andExpect(flash().attribute("success", containsString("Пароль змінено")));
        mvc.perform(post("/login").with(csrf()).param("username", "olena.koval").param("password", "password123"))
                .andExpect(redirectedUrl("/login?error"));
        login("olena.koval", "newpass123");
    }

    @Test
    void adminDeletesUserButKeepsTheirRequests() throws Exception {
        AppUser u = users.create("olena", "Олена Коваль", "password123", AppUser.Role.USER);
        MockHttpSession olenaSession = login("olena", "password123");
        mvc.perform(post("/requests").session(olenaSession).with(csrf())
                .param("establishment", "Амбулаторія №2").param("text", "Звіт по вакцинації"))
                .andExpect(status().is3xxRedirection());
        var admin = user("admin").roles("ADMIN");
        AppUser me = users.byUsername("admin");

        mvc.perform(get("/users").with(admin)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Менеджер технічної підтримки")))
                .andExpect(content().string(containsString("Його запити до БА (1 шт.)")));
        mvc.perform(post("/users/" + u.getId() + "/delete").with(user("olena").roles("USER")).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/users/" + me.getId() + "/delete").with(admin).with(csrf()))
                .andExpect(flash().attribute("error", containsString("власний")));

        mvc.perform(post("/users/" + u.getId() + "/delete").with(admin).with(csrf()))
                .andExpect(flash().attribute("success", "Користувача «Олена Коваль» видалено"));
        assertThat(repo.findById(u.getId())).isEmpty();
        mvc.perform(get("/").session(olenaSession)).andExpect(redirectedUrl("/login?expired"));
        mvc.perform(post("/login").with(csrf()).param("username", "olena").param("password", "password123"))
                .andExpect(redirectedUrl("/login?error"));

        // запит лишився, автор показується з позначкою
        mvc.perform(get("/requests").with(admin)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Звіт по вакцинації")))
                .andExpect(content().string(containsString("Олена Коваль")))
                .andExpect(content().string(containsString("користувача видалено")));
        mvc.perform(get("/requests/export.xlsx").with(admin)).andExpect(status().isOk());
    }

    @Test
    void onlyOneHeadOfDepartment() throws Exception {
        var admin = org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user("admin").roles("ADMIN");
        mvc.perform(get("/users").with(admin)).andExpect(content().string(org.hamcrest.Matchers.not(containsString("<option value=\"ADMIN\""))));
        mvc.perform(post("/users").with(admin).with(csrf()).param("username", "second.head").param("fullName", "Другий")
                        .param("password", "password123").param("role", "ADMIN"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash().attribute("error", containsString("лише один")));
        assertThat(users.all().stream().noneMatch(u -> u.getUsername().equals("second.head"))).isTrue();
        AppUser m = users.create("one.manager", "Менеджер", "password123", AppUser.Role.USER);
        try {
            mvc.perform(post("/users/" + m.getId()).with(admin).with(csrf()).param("username", "one.manager").param("fullName", "Менеджер")
                            .param("role", "ADMIN").param("enabled", "true"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash().attribute("error", containsString("лише один")));
            assertThat(users.byId(m.getId()).getRole()).isEqualTo(AppUser.Role.USER);
        } finally {
            users.delete(m.getId(), "admin");
        }
    }

    @Test
    void adminRenamesSelfAndLogsInAgain() throws Exception {
        AppUser me = users.byUsername("admin");
        MockHttpSession s = login("admin", "test-admin-pass");
        mvc.perform(get("/users").session(s)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Керівник відділу технічної підтримки")));
        mvc.perform(post("/users/" + me.getId()).session(s).with(csrf())
                        .param("username", "chief").param("fullName", me.getFullName()).param("role", "ADMIN").param("enabled", "true"))
                .andExpect(redirectedUrl("/login?renamed"));
        mvc.perform(get("/users").session(s)).andExpect(status().is3xxRedirection());
        login("chief", "test-admin-pass");
    }
}
