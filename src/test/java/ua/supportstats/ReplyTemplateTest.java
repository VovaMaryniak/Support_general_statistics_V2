package ua.supportstats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import ua.supportstats.domain.AppUser;
import ua.supportstats.repo.ReplyTemplateRepository;
import ua.supportstats.service.UserService;

/** «Шаблони відповідей»: спільні для відділу, поля для заповнення, права на видалення, лічильник копіювань. */
@AutoConfigureMockMvc
class ReplyTemplateTest extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired UserService users;
    @Autowired ReplyTemplateRepository repo;

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM reply_templates WHERE title LIKE 'Тест:%'");
        jdbc.update("DELETE FROM audit_log");
        jdbc.update("DELETE FROM app_users WHERE username IN ('tpl_m1', 'tpl_m2')");
    }

    @Test
    void sharedTemplatesWithFieldsAndRights() throws Exception {
        users.create("tpl_m1", "Менеджер Один", "password123", AppUser.Role.USER);
        users.create("tpl_m2", "Менеджер Два", "password123", AppUser.Role.USER);
        var m1 = user("tpl_m1").roles("USER");
        var m2 = user("tpl_m2").roles("USER");

        // Стартовий набір є одразу
        mvc.perform(get("/templates").with(m1)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Привітання")))
                .andExpect(content().string(containsString("Шаблони відповідей")));

        // Порожня назва — помилка
        mvc.perform(post("/templates").with(m1).with(csrf()).param("title", " ").param("body", "текст"))
                .andExpect(flash().attribute("error", "Вкажіть назву шаблону"));

        // Додавання: група підлаштовується під наявне написання
        mvc.perform(post("/templates").with(m1).with(csrf()).param("title", "Тест: скидання пароля").param("group", "уточнення")
                .param("body", "Добрий день, {Ім’я}! Пароль для {Заклад} скинуто.")).andExpect(status().is3xxRedirection());
        var t = repo.findAll().stream().filter(x -> x.getTitle().equals("Тест: скидання пароля")).findFirst().orElseThrow();
        assertThat(t.getGroupName()).isEqualTo("Уточнення");
        assertThat(t.getFields()).containsExactly("Ім’я", "Заклад");

        // Інший менеджер бачить шаблон і поля для заповнення, може редагувати
        mvc.perform(get("/templates").with(m2).param("q", "скидання"))
                .andExpect(content().string(containsString("Тест: скидання пароля")))
                .andExpect(content().string(containsString("data-field=\"Заклад\"")))
                .andExpect(content().string(not(containsString("Привітання"))));
        mvc.perform(post("/templates").with(m2).with(csrf()).param("id", "" + t.getId()).param("title", "Тест: скидання пароля")
                .param("group", "Уточнення").param("body", "Вітаю, {Ім’я}! Пароль скинуто."))
                .andExpect(flash().attribute("success", containsString("збережено")));
        assertThat(count("module = 'TEMPLATES' AND action = 'UPDATE' AND details LIKE '%Текст: «Добрий день%→ «Вітаю%'")).isEqualTo(1);

        // Копіювання рахується і не засмічує історію змін
        mvc.perform(post("/templates/" + t.getId() + "/used").with(m2).with(csrf())).andExpect(status().isOk());
        assertThat(repo.findById(t.getId()).orElseThrow().getUses()).isEqualTo(1);
        assertThat(count("module = 'TEMPLATES' AND action <> 'CREATE' AND action <> 'UPDATE'")).isZero();

        // Видалити може лише автор або керівник
        mvc.perform(post("/templates/" + t.getId() + "/delete").with(m2).with(csrf()))
                .andExpect(flash().attribute("error", containsString("автор")));
        mvc.perform(post("/templates/" + t.getId() + "/delete").with(m1).with(csrf()))
                .andExpect(flash().attribute("success", containsString("видалено")));
        assertThat(repo.existsById(t.getId())).isFalse();

        // Excel — лише керівник
        mvc.perform(get("/templates/export.xlsx").with(m1)).andExpect(status().isForbidden());
        mvc.perform(get("/templates/export.xlsx").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
    }

    private long count(String where) {
        Long n = jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE " + where, Long.class);
        return n == null ? 0 : n;
    }
}
