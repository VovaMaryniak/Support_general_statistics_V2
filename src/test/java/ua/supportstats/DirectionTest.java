package ua.supportstats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import ua.supportstats.domain.Absence;
import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.Source;
import ua.supportstats.repo.DirectionMemberRepository;
import ua.supportstats.service.AbsenceService;
import ua.supportstats.service.InteractionService;
import ua.supportstats.service.UserService;

@AutoConfigureMockMvc
class DirectionTest extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired UserService users;
    @Autowired DirectionMemberRepository members;
    @Autowired InteractionService interactions;
    @Autowired AbsenceService absences;

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM absences");
        jdbc.update("DELETE FROM direction_members");
        jdbc.update("DELETE FROM app_users WHERE username IN ('kateryna', 'mariia', 'oksana')");
    }

    String newOutlook(String id) {
        return interactions.upsert(Source.OUTLOOK, id, Instant.now(), it -> it.setChannel("Пошта"), null, false)
                .interaction().getManager();
    }

    @Test
    void responsibleManagersAndAutoAssignment() throws Exception {
        AppUser k = users.create("kateryna", "Катерина Вітик", "password123", AppUser.Role.USER);
        AppUser m = users.create("mariia", "Марія Пиндик", "password123", AppUser.Role.USER);
        AppUser o = users.create("oksana", "Оксана Кожушко", "password123", AppUser.Role.USER);
        var admin = user("admin").roles("ADMIN");

        mvc.perform(get("/directions").with(user("kateryna").roles("USER"))).andExpect(status().isForbidden());
        mvc.perform(post("/directions/outlook/members").with(user("kateryna").roles("USER")).with(csrf()).param("userId", "" + k.getId()))
                .andExpect(status().isForbidden());

        for (AppUser u : new AppUser[]{k, m, o}) {
            mvc.perform(post("/directions/outlook/members").with(admin).with(csrf()).param("userId", "" + u.getId()))
                    .andExpect(flash().attribute("success", containsString("відповідальний за «Outlook»")));
        }
        mvc.perform(post("/directions/outlook/members").with(admin).with(csrf()).param("userId", "" + k.getId()))
                .andExpect(flash().attribute("error", containsString("вже відповідає")));
        mvc.perform(post("/directions/jira/members").with(admin).with(csrf()).param("userId", "" + m.getId()))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post("/directions/viber/members").with(admin).with(csrf()).param("userId", "" + m.getId()))
                .andExpect(flash().attribute("error", "Невідомий напрямок"));

        // Без автопризначення менеджер не підставляється
        assertThat(newOutlook("a0")).isEmpty();

        // За порядком: основний — Катерина
        mvc.perform(post("/directions/outlook/settings").with(admin).with(csrf()).param("autoAssign", "true").param("mode", "ORDER"))
                .andExpect(flash().attribute("success", containsString("автоматично")));
        assertThat(newOutlook("a1")).isEqualTo("Катерина Вітик");

        // Катерина у відпустці — береться наступна (Марія)
        LocalDate today = LocalDate.now(ZoneId.of("Europe/Kyiv"));
        absences.create(k.getId(), Absence.Type.VACATION, today, today.plusDays(3), null, null, "", "test");
        assertThat(newOutlook("a2")).isEqualTo("Марія Пиндик");

        // Переміщення: Оксана на перше місце
        var oMember = members.findBySourceAndUserId(Source.OUTLOOK, o.getId()).orElseThrow();
        mvc.perform(post("/directions/members/" + oMember.getId() + "/move").with(admin).with(csrf()).param("delta", "-1"));
        mvc.perform(post("/directions/members/" + oMember.getId() + "/move").with(admin).with(csrf()).param("delta", "-1"));
        assertThat(members.findBySourceOrderByPositionAscIdAsc(Source.OUTLOOK).getFirst().getUser().getId()).isEqualTo(o.getId());
        assertThat(newOutlook("a3")).isEqualTo("Оксана Кожушко");

        // По черзі між доступними (Катерина у відпустці): Оксана, Марія, Оксана…
        mvc.perform(post("/directions/outlook/settings").with(admin).with(csrf()).param("autoAssign", "true").param("mode", "ROUND_ROBIN"));
        String r1 = newOutlook("b1"), r2 = newOutlook("b2"), r3 = newOutlook("b3");
        assertThat(r1).isNotEqualTo(r2);
        assertThat(r3).isEqualTo(r1);
        assertThat(java.util.List.of(r1, r2)).containsExactlyInAnyOrder("Оксана Кожушко", "Марія Пиндик");

        // Уже вказаного менеджера не змінюємо; інші джерела не зачіпаються
        assertThat(interactions.upsert(Source.OUTLOOK, "c1", Instant.now(), it -> it.setManager("Іван"), null, false)
                .interaction().getManager()).isEqualTo("Іван");
        assertThat(interactions.upsert(Source.BINOTEL, "c2", Instant.now(), it -> {}, null, false)
                .interaction().getManager()).isEmpty();

        // Сторінка та бокове меню менеджера
        mvc.perform(get("/directions").with(admin)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Jira Service Management")))
                .andExpect(content().string(containsString("Відпустка")))
                .andExpect(content().string(containsString("без менеджера")));
        mvc.perform(get("/").with(user("mariia").roles("USER")))
                .andExpect(content().string(containsString("Відповідальний: Outlook, Jira SM")));
        mvc.perform(get("/interactions").param("manager", "none").param("source", "OUTLOOK").with(admin))
                .andExpect(status().isOk());

        // Зняти з напрямку
        mvc.perform(post("/directions/members/" + oMember.getId() + "/delete").with(admin).with(csrf()))
                .andExpect(flash().attribute("success", containsString("більше не відповідає")));
        assertThat(members.findBySourceOrderByPositionAscIdAsc(Source.OUTLOOK)).hasSize(2);
    }
}
