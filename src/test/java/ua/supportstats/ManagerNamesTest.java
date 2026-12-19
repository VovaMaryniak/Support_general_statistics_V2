package ua.supportstats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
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
import ua.supportstats.domain.Source;
import ua.supportstats.service.InteractionService;
import ua.supportstats.service.ManagerNameService;
import ua.supportstats.service.UserService;

@AutoConfigureMockMvc
class ManagerNamesTest extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired UserService users;
    @Autowired InteractionService interactions;
    @Autowired ManagerNameService names;

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM workoffs");
        jdbc.update("DELETE FROM absences");
        jdbc.update("DELETE FROM manager_aliases");
        jdbc.update("DELETE FROM app_users WHERE username IN ('maria', 'vova', 'olesia', 'olia', 'okh', 'oksana')");
    }

    void call(String id, String manager) {
        interactions.upsert(Source.BINOTEL, id, Instant.now(), it -> it.setManager(manager));
    }

    long count(String manager) {
        return jdbc.queryForObject("SELECT count(*) FROM interactions WHERE manager = ?", Long.class, manager);
    }

    @Test
    void renameUpdatesInteractionsAndOldNamesCanBeBound() throws Exception {
        var admin = user("admin").roles("ADMIN");
        AppUser maria = users.create("maria", "Марія Пиндик", "password123", AppUser.Role.USER);
        call("c1", "Марія Пиндик");
        call("c2", "Марія Пиндик");
        call("c3", "Іван Сірко");
        jdbc.update("INSERT INTO workoffs (user_id, kind, work_date, minutes, created_by) VALUES (?, 'OWED', current_date, 30, 'Марія Пиндик')", maria.getId());

        // Перейменування: у зверненнях — нове ім'я
        mvc.perform(post("/users/" + maria.getId()).with(admin).with(csrf()).param("username", "maria")
                        .param("fullName", "Марія").param("role", "USER").param("enabled", "true"))
                .andExpect(flash().attribute("success", containsString("«Марія Пиндик» тепер «Марія»")));
        assertThat(count("Марія")).isEqualTo(2);
        assertThat(count("Марія Пиндик")).isZero();
        assertThat(jdbc.queryForObject("SELECT created_by FROM workoffs", String.class)).isEqualTo("Марія"); // «вніс(-ла)» теж
        // Джерело знову надсилає старе ім'я — записується поточне
        call("c4", "Марія Пиндик");
        call("c1", "марія пиндик");
        assertThat(count("Марія")).isEqualTo(3);
        assertThat(count("Марія Пиндик") + count("марія пиндик")).isZero();

        // ПІБ змінили раніше (в обхід програми): старе ім'я лишилося у зверненнях — оновлюється автоматично
        AppUser vova = users.create("vova", "Володимир Мариняк", "password123", AppUser.Role.USER);
        call("c5", "Володимир Мариняк");
        call("c6", "Володимир Мариняк");
        jdbc.update("INSERT INTO absences (user_id, type, start_at, end_at, created_by) VALUES (?, 'DAY_OFF', now(), now() + interval '1 day', 'Володимир Мариняк')", vova.getId());
        jdbc.update("UPDATE app_users SET full_name = 'Володимир' WHERE username = 'vova'");
        names.onStart(); // як після деплою
        assertThat(count("Володимир")).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT created_by FROM absences", String.class)).isEqualTo("Володимир");
        assertThat(count("Володимир Мариняк")).isZero();

        // Новий користувач: звернення з його повним ім'ям одразу отримують поточне ім'я
        call("c7", "Олеся Іванішив");
        users.create("olesia", "Олеся", "password123", AppUser.Role.USER);
        assertThat(count("Олеся")).isEqualTo(1);

        // Неоднозначно (два різні імена на одного користувача) — не чіпаємо, лишається для ручного вибору
        call("c8", "Оля Петренко");
        call("c9", "Оля Іванова");
        users.create("olia", "Оля", "password123", AppUser.Role.USER);
        assertThat(count("Оля Петренко") + count("Оля Іванова")).isEqualTo(2);
        assertThat(names.unknown()).extracting(ManagerNameService.Unknown::name).containsExactly("Іван Сірко", "Оля Іванова", "Оля Петренко");
        mvc.perform(get("/users").with(admin)).andExpect(content().string(containsString("Імена у зверненнях без користувача")));

        // Ім'я менеджера збігається з керівником відділу (окремий обліковий запис «Оксана Кожушко»):
        // звернення ведуть менеджери — вони переходять до менеджера «Оксана»; «вніс(-ла)» керівника не чіпаємо
        users.create("okh", "Оксана Кожушко", "password123", AppUser.Role.ADMIN);
        call("c10", "Оксана Кожушко");
        call("c11", "Оксана Кожушко");
        jdbc.update("INSERT INTO workoffs (user_id, kind, work_date, minutes, created_by) VALUES (?, 'WORKED', current_date, 30, 'Оксана Кожушко')", vova.getId());
        users.create("oksana", "Оксана", "password123", AppUser.Role.USER);
        assertThat(count("Оксана")).isEqualTo(2);
        call("c12", "Оксана Кожушко"); // нове з джерела — теж менеджеру
        assertThat(count("Оксана")).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM workoffs WHERE created_by = 'Оксана Кожушко'", Long.class)).isEqualTo(1);

        // Ручна прив'язка
        mvc.perform(post("/users/names/bind").with(admin).with(csrf()).param("name", "Іван Сірко").param("userId", "" + vova.getId()))
                .andExpect(flash().attribute("success", containsString("оновлено звернень 1")));
        assertThat(count("Володимир")).isEqualTo(3);
        mvc.perform(post("/users/names/bind").with(user("maria").roles("USER")).with(csrf()).param("name", "x").param("userId", "1"))
                .andExpect(status().isForbidden());
    }
}
