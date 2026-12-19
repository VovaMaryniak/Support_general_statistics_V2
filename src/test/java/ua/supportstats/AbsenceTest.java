package ua.supportstats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.LocalDate;
import java.time.ZoneId;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import ua.supportstats.domain.Absence;
import ua.supportstats.domain.AppUser;
import ua.supportstats.repo.AbsenceRepository;
import ua.supportstats.service.UserService;

@AutoConfigureMockMvc
class AbsenceTest extends IntegrationTestBase {
    static final ZoneId KYIV = ZoneId.of("Europe/Kyiv");

    @Autowired MockMvc mvc;
    @Autowired UserService users;
    @Autowired AbsenceRepository repo;

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM absences");
        jdbc.update("DELETE FROM app_users WHERE username IN ('maria', 'oksana')");
    }

    @Test
    void headMarksAbsences() throws Exception {
        AppUser maria = users.create("maria", "Марія Пиндик", "password123", AppUser.Role.USER);
        AppUser oksana = users.create("oksana", "Оксана Кожушко", "password123", AppUser.Role.USER);
        var admin = user("admin").roles("ADMIN");
        LocalDate today = LocalDate.now(KYIV);

        mvc.perform(get("/absences").with(user("maria").roles("USER"))).andExpect(status().isForbidden());
        mvc.perform(post("/absences").with(user("maria").roles("USER")).with(csrf())).andExpect(status().isForbidden());

        // Відпустка на сьогодні + 6 днів
        mvc.perform(post("/absences").with(admin).with(csrf()).param("userId", "" + maria.getId()).param("type", "VACATION")
                        .param("fromDate", today.toString()).param("toDate", today.plusDays(6).toString()).param("comment", "щорічна"))
                .andExpect(flash().attribute("success", containsString("(7 днів)")));
        // Вихідний — один день у майбутньому
        mvc.perform(post("/absences").with(admin).with(csrf()).param("userId", "" + oksana.getId()).param("type", "DAY_OFF")
                        .param("fromDate", today.plusDays(2).toString()))
                .andExpect(flash().attribute("success", containsString("Вихідний")));
        // Був відсутній: період з часом
        String d = today.minusDays(1).toString();
        mvc.perform(post("/absences").with(admin).with(csrf()).param("userId", "" + oksana.getId()).param("type", "ABSENT")
                        .param("fromTime", d + "T10:00").param("toTime", d + "T12:30"))
                .andExpect(flash().attribute("success", containsString("10:00–12:30 (2 год 30 хв)")));
        // Помилки: кінець раніше за початок, немає часу, дати навпаки
        mvc.perform(post("/absences").with(admin).with(csrf()).param("userId", "" + oksana.getId()).param("type", "ABSENT")
                        .param("fromTime", d + "T12:00").param("toTime", d + "T10:00"))
                .andExpect(flash().attribute("error", containsString("пізніше")));
        mvc.perform(post("/absences").with(admin).with(csrf()).param("userId", "" + oksana.getId()).param("type", "ABSENT"))
                .andExpect(flash().attribute("error", containsString("з якого і до якого")));
        mvc.perform(post("/absences").with(admin).with(csrf()).param("userId", "" + oksana.getId()).param("type", "DAY_OFF")
                        .param("fromDate", today.toString()).param("toDate", today.minusDays(1).toString()))
                .andExpect(flash().attribute("error", containsString("раніше")));
        assertThat(repo.count()).isEqualTo(3);

        Absence absent = repo.findAll().stream().filter(a -> a.getType() == Absence.Type.ABSENT).findFirst().orElseThrow();
        assertThat(absent.getStartAt()).isEqualTo(today.minusDays(1).atTime(10, 0).atZone(KYIV).toInstant());

        mvc.perform(get("/absences").with(admin)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Марія Пиндик")))
                .andExpect(content().string(containsString("Відпустка")))
                .andExpect(content().string(containsString("Працює")))       // Оксана сьогодні працює
                .andExpect(content().string(containsString("Далі: Вихідний")));
        mvc.perform(get("/users").with(admin)).andExpect(content().string(containsString("Відпустка")));

        // Фільтр за менеджером і видалення
        mvc.perform(get("/absences").param("manager", "" + oksana.getId()).with(admin))
                .andExpect(content().string(not(containsString("щорічна"))));
        Absence vacation = repo.findAll().stream().filter(a -> a.getType() == Absence.Type.VACATION).findFirst().orElseThrow();
        mvc.perform(post("/absences/" + vacation.getId() + "/delete").with(admin).with(csrf()))
                .andExpect(flash().attribute("success", containsString("Запис видалено")));
        assertThat(repo.count()).isEqualTo(2);

        // Видалення користувача прибирає його записи
        mvc.perform(post("/users/" + oksana.getId() + "/delete").with(admin).with(csrf())).andExpect(status().is3xxRedirection());
        assertThat(repo.count()).isZero();
    }
}
