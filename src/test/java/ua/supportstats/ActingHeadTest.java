package ua.supportstats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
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

import ua.supportstats.domain.AppUser;
import ua.supportstats.repo.ActingHeadRepository;
import ua.supportstats.service.UserService;

/** В.о. керівника відділу: права керівника лише на визначений період, керівника не чіпає, призначає лише керівник. */
@AutoConfigureMockMvc
class ActingHeadTest extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired UserService users;
    @Autowired ActingHeadRepository repo;

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM acting_heads");
        jdbc.update("DELETE FROM audit_log");
        jdbc.update("DELETE FROM app_users WHERE username IN ('act_m1', 'act_m2')");
    }

    @Test
    void actingHeadGetsRightsForPeriodOnly() throws Exception {
        AppUser m1 = users.create("act_m1", "Катерина Виконувач", "password123", AppUser.Role.USER);
        AppUser m2 = users.create("act_m2", "Марія Друга", "password123", AppUser.Role.USER);
        var head = user("admin").roles("ADMIN");
        var kat = user("act_m1").roles("USER");
        LocalDate today = LocalDate.now(ZoneId.of("Europe/Kyiv"));
        long headId = users.byUsername("admin").getId();

        mvc.perform(get("/users").with(kat)).andExpect(status().isForbidden());

        // Керівник призначає Катерину на 3 дні
        mvc.perform(post("/users/acting").with(head).with(csrf()).param("userId", "" + m1.getId())
                        .param("fromDate", today.toString()).param("toDate", today.plusDays(2).toString()).param("note", "відпустка"))
                .andExpect(flash().attribute("success", containsString("Катерина Виконувач")));

        // Тепер у неї права керівника, а в сайдбарі й на огляді — позначка
        mvc.perform(get("/users").with(kat)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Зараз обов’язки керівника виконує")))
                .andExpect(content().string(containsString("Призначати й завершувати виконання обов’язків може лише керівник")));
        mvc.perform(get("/").with(kat)).andExpect(content().string(containsString("Ви виконуєте обов’язки керівника відділу")));
        mvc.perform(get("/").with(user("act_m2").roles("USER")))
                .andExpect(content().string(containsString("Обов’язки керівника відділу технічної підтримки виконує Катерина Виконувач")));

        // Але призначати в.о. та змінювати обліковий запис керівника вона не може
        mvc.perform(post("/users/acting").with(kat).with(csrf()).param("userId", "" + m2.getId())
                        .param("fromDate", today.plusDays(10).toString()).param("toDate", today.plusDays(11).toString()))
                .andExpect(flash().attribute("error", containsString("лише керівник")));
        mvc.perform(post("/users/" + headId + "/password").with(kat).with(csrf()).param("password", "hacked-pass-1"))
                .andExpect(flash().attribute("error", containsString("лише він сам")));

        // Періоди не перетинаються; минулий не призначається
        mvc.perform(post("/users/acting").with(head).with(csrf()).param("userId", "" + m2.getId())
                        .param("fromDate", today.plusDays(1).toString()).param("toDate", today.plusDays(5).toString()))
                .andExpect(flash().attribute("error", containsString("перетинається")));
        mvc.perform(post("/users/acting").with(head).with(csrf()).param("userId", "" + m2.getId())
                        .param("fromDate", today.minusDays(5).toString()).param("toDate", today.minusDays(1).toString()))
                .andExpect(flash().attribute("error", containsString("минув")));

        // Майбутній період іншої людини не дає прав зараз
        mvc.perform(post("/users/acting").with(head).with(csrf()).param("userId", "" + m2.getId())
                        .param("fromDate", today.plusDays(10).toString()).param("toDate", today.plusDays(12).toString()))
                .andExpect(flash().attribute("success", containsString("Марія Друга")));
        mvc.perform(get("/users").with(user("act_m2").roles("USER"))).andExpect(status().isForbidden());

        // Завершення достроково — права зникають одразу
        long id = repo.findAll().stream().filter(a -> a.getUser().getId().equals(m1.getId())).findFirst().orElseThrow().getId();
        mvc.perform(post("/users/acting/" + id + "/finish").with(head).with(csrf()))
                .andExpect(flash().attribute("success", containsString("завершено")));
        mvc.perform(get("/users").with(kat)).andExpect(status().isForbidden());
        assertThat(repo.count()).isEqualTo(1); // сьогоднішній період скасовано, майбутній лишився
    }
}
