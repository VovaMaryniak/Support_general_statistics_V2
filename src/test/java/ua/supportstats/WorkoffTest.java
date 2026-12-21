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
import ua.supportstats.domain.Workoff;
import ua.supportstats.repo.WorkoffRepository;
import ua.supportstats.service.UserService;
import ua.supportstats.service.WorkoffService;

@AutoConfigureMockMvc
class WorkoffTest extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired UserService users;
    @Autowired WorkoffRepository repo;
    @Autowired WorkoffService service;

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM workoffs");
        jdbc.update("DELETE FROM app_users WHERE username IN ('maria', 'oksana')");
    }

    @Test
    void headRecordsAndManagersOnlyView() throws Exception {
        AppUser maria = users.create("maria", "Марія Пиндик", "password123", AppUser.Role.USER);
        AppUser oksana = users.create("oksana", "Оксана Кожушко", "password123", AppUser.Role.USER);
        var admin = user("admin").roles("ADMIN");
        var mariaUser = user("maria").roles("USER");

        // Борг 8 год, відпрацьовано 2 год 30 хв + 1 год
        mvc.perform(post("/workoffs").with(admin).with(csrf()).param("userId", "" + maria.getId()).param("kind", "OWED")
                        .param("date", "2026-12-01").param("hours", "8").param("comment", "лікарняний без довідки"))
                .andExpect(flash().attribute("success", containsString("8 год (01.12.2026)")));
        mvc.perform(post("/workoffs").with(admin).with(csrf()).param("userId", "" + maria.getId()).param("kind", "WORKED")
                        .param("date", "2026-12-06").param("hours", "2").param("minutes", "30"))
                .andExpect(flash().attribute("success", containsString("2 год 30 хв")));
        mvc.perform(post("/workoffs").with(admin).with(csrf()).param("userId", "" + maria.getId()).param("kind", "WORKED")
                        .param("date", "2026-12-07").param("hours", "1"))
                .andExpect(status().is3xxRedirection());
        // Помилки
        mvc.perform(post("/workoffs").with(admin).with(csrf()).param("userId", "" + maria.getId()).param("kind", "WORKED")
                        .param("date", "2026-12-07"))
                .andExpect(flash().attribute("error", containsString("кількість часу")));
        mvc.perform(post("/workoffs").with(admin).with(csrf()).param("userId", "" + maria.getId()).param("kind", "WORKED")
                        .param("date", "2026-12-07").param("hours", "1").param("minutes", "75"))
                .andExpect(flash().attribute("error", containsString("хвилини")));
        mvc.perform(post("/workoffs").with(admin).with(csrf()).param("kind", "OWED").param("date", "2026-12-07").param("hours", "1"))
                .andExpect(flash().attribute("error", containsString("менеджера")));
        assertThat(repo.count()).isEqualTo(3);

        var b = service.balanceOf(maria).orElseThrow();
        assertThat(b.owed()).isEqualTo(480);
        assertThat(b.worked()).isEqualTo(210);
        assertThat(b.remainingText()).isEqualTo("4 год 30 хв");
        assertThat(service.balanceOf(oksana).orElseThrow().hasDebt()).isFalse();
        assertThat(service.balances().getFirst().user().getId()).isEqualTo(maria.getId());

        // Керівник бачить форму; менеджер — лише перегляд, без форми та кнопок видалення
        mvc.perform(get("/workoffs").with(admin)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Новий запис")))
                .andExpect(content().string(containsString("Має години до відпрацювання")))
                .andExpect(content().string(containsString("Залишилось 4 год 30 хв")));
        mvc.perform(get("/workoffs").with(mariaUser)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Лише перегляд")))
                .andExpect(content().string(containsString("Вам потрібно відпрацювати 4 год 30 хв")))
                .andExpect(content().string(containsString("лікарняний без довідки")))
                .andExpect(content().string(not(containsString("Новий запис"))))
                .andExpect(content().string(not(containsString("/delete"))));
        mvc.perform(get("/workoffs").with(user("oksana").roles("USER")))
                .andExpect(content().string(containsString("У вас немає годин до відпрацювання")));

        // Менеджер не може нічого змінити
        mvc.perform(post("/workoffs").with(mariaUser).with(csrf()).param("userId", "" + maria.getId()).param("kind", "WORKED")
                .param("date", "2026-12-08").param("hours", "5")).andExpect(status().isForbidden());
        Workoff owed = repo.findAll().stream().filter(w -> w.getKind() == Workoff.Kind.OWED).findFirst().orElseThrow();
        mvc.perform(post("/workoffs/" + owed.getId() + "/delete").with(mariaUser).with(csrf())).andExpect(status().isForbidden());
        assertThat(repo.count()).isEqualTo(3);

        // Фільтр і видалення керівником
        mvc.perform(get("/workoffs").param("manager", "" + oksana.getId()).with(admin))
                .andExpect(content().string(not(containsString("лікарняний без довідки"))));
        mvc.perform(post("/workoffs/" + owed.getId() + "/delete").with(admin).with(csrf()))
                .andExpect(flash().attribute("success", containsString("Запис видалено")));
        assertThat(service.balanceOf(maria).orElseThrow().extraText()).isEqualTo("3 год 30 хв");

        // Видалення користувача прибирає його записи
        mvc.perform(post("/users/" + maria.getId() + "/delete").with(admin).with(csrf())).andExpect(status().is3xxRedirection());
        assertThat(repo.count()).isZero();
    }

    @Test
    void overtimeSectionSeparateFromWorkoffs() throws Exception {
        AppUser maria = users.create("maria", "Марія Пиндик", "password123", AppUser.Role.USER);
        var admin = user("admin").roles("ADMIN");
        mvc.perform(post("/workoffs").with(admin).with(csrf()).param("userId", "" + maria.getId()).param("kind", "EARNED")
                        .param("date", "2026-12-10").param("hours", "5").param("comment", "чергування у вихідний"))
                .andExpect(redirectedUrl("/workoffs?tab=overtime"));
        mvc.perform(post("/workoffs").with(admin).with(csrf()).param("userId", "" + maria.getId()).param("kind", "USED")
                .param("date", "2026-12-12").param("hours", "1").param("minutes", "30").param("back", "/workoffs?tab=overtime"));
        mvc.perform(post("/workoffs").with(admin).with(csrf()).param("userId", "" + maria.getId()).param("kind", "OWED")
                .param("date", "2026-12-12").param("hours", "2").param("comment", "запізнення"));

        var b = service.balanceOf(maria).orElseThrow();
        assertThat(b.availableText()).isEqualTo("3 год 30 хв");
        assertThat(b.remainingText()).isEqualTo("2 год"); // борг і напрацювання рахуються окремо

        mvc.perform(get("/workoffs").param("tab", "overtime").with(admin)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Напрацювання менеджерів")))
                .andExpect(content().string(containsString("Доступно 3 год 30 хв")))
                .andExpect(content().string(containsString("чергування у вихідний")))
                .andExpect(content().string(not(containsString("запізнення"))))
                .andExpect(content().string(containsString("Новий запис напрацювання")));
        mvc.perform(get("/workoffs").with(admin)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Відпрацювання та напрацювання")))
                .andExpect(content().string(containsString("запізнення")))
                .andExpect(content().string(not(containsString("чергування у вихідний"))));
        mvc.perform(get("/workoffs").param("tab", "overtime").with(user("maria").roles("USER")))
                .andExpect(content().string(containsString("У вас є напрацювання: 3 год 30 хв")));
        mvc.perform(get("/workoffs/export.xlsx").with(admin)).andExpect(status().isOk());
    }
}
