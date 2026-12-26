package ua.supportstats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Instant;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.CallStatus;
import ua.supportstats.domain.Source;
import ua.supportstats.repo.BugRepository;
import ua.supportstats.service.InteractionService;
import ua.supportstats.service.UserService;

/** «Історія змін»: дії в модулях записуються з подробицями, права перегляду, входи в систему. */
@AutoConfigureMockMvc
class HistoryTest extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired UserService users;
    @Autowired InteractionService interactions;
    @Autowired BugRepository bugs;

    @org.junit.jupiter.api.BeforeEach
    void clearLog() {
        jdbc.update("DELETE FROM audit_log"); // записи інших тестів
    }

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM audit_log");
        jdbc.update("DELETE FROM bugs");
        jdbc.update("DELETE FROM notes");
        jdbc.update("DELETE FROM app_users WHERE username IN ('hist_m1', 'hist_new')");
    }

    private long count(String where) {
        Long n = jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE " + where, Long.class);
        return n == null ? 0 : n;
    }

    @Test
    void changesAreRecordedPerModule() throws Exception {
        users.create("hist_m1", "Катерина Історія", "password123", AppUser.Role.USER);
        var m1 = user("hist_m1").roles("USER");
        var admin = user("admin").roles("ADMIN");

        // Картка дзвінка: що саме змінилося
        var call = interactions.upsert(Source.BINOTEL, "h1", Instant.now(), it -> {
            it.setStatus(CallStatus.ANSWERED);
            it.setCustomerName("Мороз Тетяна");
        }).interaction();
        mvc.perform(post("/interactions/" + call.getId()).with(m1).with(csrf()).param("question", "Не відправляється епізод")
                .param("customerName", "Мороз Тетяна").param("customerOrg", "Амбулаторія с. Петрівка"))
                .andExpect(status().is3xxRedirection());
        assertThat(count("module = 'INTERACTIONS' AND action = 'UPDATE' AND entity_id = " + call.getId()
                + " AND details LIKE '%Питання: — → «Не відправляється епізод»%' AND details LIKE '%Заклад: — → «Амбулаторія с. Петрівка»%'"
                + " AND details NOT LIKE '%ПІБ клієнта%' AND user_name = 'Катерина Історія'")).isEqualTo(1);

        // Баг: створення і зміна статусу з подробицями
        mvc.perform(post("/bugs").with(m1).with(csrf()).param("title", "Помилка 500 у довідці")).andExpect(status().is3xxRedirection());
        long bugId = bugs.findFirstByTitleIgnoreCase("Помилка 500 у довідці").orElseThrow().getId();
        mvc.perform(post("/bugs/" + bugId + "/status").with(m1).with(csrf()).param("status", "IN_PROGRESS"));
        assertThat(count("module = 'BUGS' AND action = 'CREATE' AND entity_id = " + bugId)).isEqualTo(1);
        assertThat(count("module = 'BUGS' AND action = 'STATUS' AND entity_label = 'Помилка 500 у довідці' AND details LIKE '%Статус: «Відкрито» → «В роботі»%'")).isEqualTo(1);

        // Невдала дія (помилка) не записується; особисті закладки — теж
        long before = count("TRUE");
        mvc.perform(post("/bugs").with(m1).with(csrf()).param("title", " ")).andExpect(flash().attribute("error", containsString("назві")));
        mvc.perform(post("/notes").with(m1).with(csrf()).param("title", "Особисте"));
        assertThat(count("TRUE")).isEqualTo(before);

        // Історія на сторінці бага не показується (лише для карток дзвінків)
        mvc.perform(get("/bugs/" + bugId).with(admin)).andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Статус: «Відкрито» → «В роботі»"))));
        // На картці дзвінка керівник бачить історію змін
        mvc.perform(get("/interactions/" + call.getId()).with(admin))
                .andExpect(content().string(containsString("Питання: — → «Не відправляється епізод»")));

        // Дія керівника в модулі «Користувачі»: менеджер її не бачить, керівник — бачить
        mvc.perform(post("/users").with(admin).with(csrf()).param("username", "hist_new").param("fullName", "Новий Менеджер")
                .param("password", "password123").param("role", "USER")).andExpect(status().is3xxRedirection());
        assertThat(count("module = 'USERS' AND action = 'CREATE'")).isEqualTo(1);
        // Сторінка «Історія змін» — лише для керівника відділу
        mvc.perform(get("/history").with(m1)).andExpect(status().isForbidden());
        mvc.perform(get("/bugs").with(m1)).andExpect(content().string(not(containsString("href=\"/history"))));
        // На сторінці — лише зміни в картках дзвінків: без багів, менеджерів і фільтра модулів
        mvc.perform(get("/history").with(admin)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Не відправляється епізод")))
                .andExpect(content().string(containsString("Записів: 1")))
                .andExpect(content().string(not(containsString("Помилка 500 у довідці"))))
                .andExpect(content().string(not(containsString("Усі модулі"))));
        mvc.perform(get("/history").with(admin).param("module", "USERS"))
                .andExpect(content().string(not(containsString("Новий Менеджер"))));

        // Фільтр за карткою і пошук
        mvc.perform(get("/history").with(admin).param("entity", String.valueOf(call.getId())))
                .andExpect(content().string(containsString("Показано історію одного запису")))
                .andExpect(content().string(containsString("Записів: 1")));
        mvc.perform(get("/history").with(admin).param("q", "Петрівка")).andExpect(content().string(containsString("Записів: 1")));

        // Excel — лише керівник
        mvc.perform(get("/history/export.xlsx").with(m1)).andExpect(status().isForbidden());
        mvc.perform(get("/history/export.xlsx").with(admin)).andExpect(status().isOk());
    }

    @Test
    void loginsAreRecorded() throws Exception {
        mvc.perform(formLogin("/login").user("admin").password("test-admin-pass")).andExpect(status().is3xxRedirection());
        mvc.perform(formLogin("/login").user("admin").password("wrong-password")).andExpect(status().is3xxRedirection());
        assertThat(count("module = 'AUTH' AND action = 'LOGIN' AND message = 'Вхід у систему'")).isEqualTo(1);
        assertThat(count("module = 'AUTH' AND action = 'LOGIN_FAILED' AND message LIKE '%«admin»%'")).isEqualTo(1);
    }
}
