package ua.supportstats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import ua.supportstats.domain.AppUser;
import ua.supportstats.service.SystemUpdateService;
import ua.supportstats.service.UserService;

/** «Анонси оновлень системи» та «Інструкції» для менеджерів. */
@AutoConfigureMockMvc
class UpdatesGuideTest extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired UserService users;
    @Autowired SystemUpdateService updates;

    private AppUser manager(String login) {
        AppUser u = users.byUsername(login);
        return u != null ? u : users.create(login, "Олена Анонс", "password123", AppUser.Role.USER);
    }

    @Test
    void managerReadsUpdatesAndCounterResets() throws Exception {
        AppUser m = manager("upd_m1");
        jdbc.update("UPDATE app_users SET updates_seen_id = 0 WHERE id = ?", m.getId());
        long unread = updates.unread(m.getId(), false);
        assertThat(unread).isPositive();
        long adminOnly = jdbc.queryForObject("SELECT count(*) FROM system_updates WHERE audience = 'ADMIN'", Long.class);
        assertThat(updates.unread(m.getId(), true)).isEqualTo(unread + adminOnly);

        // лічильник у меню
        mvc.perform(get("/").with(user("upd_m1").roles("USER"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Анонси оновлень")))
                .andExpect(content().string(containsString("Інструкції</a>")));
        mvc.perform(get("/updates").with(user("upd_m1").roles("USER"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Анонси оновлень системи")))
                .andExpect(content().string(containsString("Пакетне заповнення карток")))
                .andExpect(content().string(containsString("Нове для вас")))
                // анонси лише для керівника менеджер не бачить, форми публікації теж
                .andExpect(content().string(not(containsString("Історія змін — лише картки дзвінків"))))
                .andExpect(content().string(not(containsString("Новий анонс"))));
        assertThat(updates.unread(m.getId(), false)).isZero();

        mvc.perform(post("/updates").with(user("upd_m1").roles("USER")).with(csrf()).param("title", "Хак"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/updates/1/delete").with(user("upd_m1").roles("USER")).with(csrf())).andExpect(status().isForbidden());
    }

    @Test
    void adminPublishesEditsAndDeletes() throws Exception {
        AppUser m = manager("upd_m2");
        updates.markSeen(m.getId());
        var admin = user("admin").roles("ADMIN");
        mvc.perform(get("/updates").with(admin)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Новий анонс")))
                .andExpect(content().string(containsString("Історія змін — лише картки дзвінків")));
        mvc.perform(post("/updates").with(admin).with(csrf()).param("title", "Нова звітність").param("kind", "IMPROVED")
                        .param("releasedOn", "2026-12-27").param("body", "- Перший пункт\nДругий пункт"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("success", containsString("опубліковано")));
        long id = jdbc.queryForObject("SELECT id FROM system_updates WHERE title = 'Нова звітність'", Long.class);
        assertThat(updates.unread(m.getId(), false)).isEqualTo(1);
        var entry = updates.list(false).stream().filter(e -> e.id() == id).findFirst().orElseThrow();
        assertThat(entry.points()).containsExactly("Перший пункт", "Другий пункт");
        assertThat(entry.kind()).isEqualTo(SystemUpdateService.Kind.IMPROVED);

        mvc.perform(post("/updates/" + id).with(admin).with(csrf()).param("title", "Нова звітність 2").param("adminOnly", "true")
                .param("releasedOn", "2026-12-27")).andExpect(status().is3xxRedirection());
        assertThat(updates.unread(m.getId(), false)).isZero(); // став лише для керівника
        mvc.perform(post("/updates/" + id + "/delete").with(admin).with(csrf())).andExpect(status().is3xxRedirection());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM system_updates WHERE id = ?", Long.class, id)).isZero();
    }

    @Test
    void guideForEveryone() throws Exception {
        mvc.perform(get("/guide").with(user("someone").roles("USER"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Вітаємо в команді технічної підтримки МІС")))
                .andExpect(content().string(containsString("/img/guide/06-quickfill.jpg")))
                .andExpect(content().string(containsString("Пакетне заповнення карток")));
        mvc.perform(get("/img/guide/05-calls.jpg").with(user("someone").roles("USER"))).andExpect(status().isOk());
        mvc.perform(get("/guide")).andExpect(status().is3xxRedirection()); // без входу — на сторінку входу
    }
}
