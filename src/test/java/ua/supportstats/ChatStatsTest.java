package ua.supportstats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.Source;
import ua.supportstats.service.ChatStatsService;
import ua.supportstats.service.DirectionService;
import ua.supportstats.service.InteractionService;
import ua.supportstats.service.UserService;

/** Статистика по чатах: підрахунок і видимість Jira/Outlook лише керівнику та відповідальним. */
@AutoConfigureMockMvc
class ChatStatsTest extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired UserService users;
    @Autowired DirectionService directions;
    @Autowired InteractionService interactions;
    @Autowired ChatStatsService stats;

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM direction_members");
        jdbc.update("DELETE FROM app_users WHERE username IN ('chat_m1', 'chat_m2')");
    }

    void msg(Source s, String id, String chat, int minutes, AppUser manager) {
        Instant at = Instant.now().minus(1, ChronoUnit.HOURS);
        interactions.upsert(s, id, at, it -> {
            it.setChatId(chat);
            it.setLastMessageAt(at.plus(minutes, ChronoUnit.MINUTES));
            if (manager != null) it.setManagerUser(manager);
        }, null, false);
    }

    @Test
    void countsAndVisibility() throws Exception {
        AppUser m1 = users.create("chat_m1", "Марія Чатова", "password123", AppUser.Role.USER);
        AppUser m2 = users.create("chat_m2", "Володимир Чатовий", "password123", AppUser.Role.USER);
        directions.add(Source.OUTLOOK, m1.getId(), null);

        msg(Source.TELEGRAM, "t1", "Група А", 10, m2);
        msg(Source.TELEGRAM, "t2", "Група А", 30, null);
        msg(Source.VIBER, "v1", "Viber-бот", 20, m2);
        msg(Source.OUTLOOK, "o1", "support@company.ua", 60, m1);
        msg(Source.JIRA, "j1", "SD", 5, m1);

        LocalDate today = LocalDate.now(ZoneId.of("Europe/Kyiv"));
        var s = stats.compute(today.minusDays(1), today, List.of(Source.TELEGRAM, Source.VIBER));
        assertThat(s.total()).isEqualTo(3);
        assertThat(s.unanswered()).isEqualTo(1);
        assertThat(s.chats()).isEqualTo(2);
        assertThat(s.avgMinutes()).isEqualTo(20.0);
        assertThat(s.byChat().get(0).label()).isEqualTo("Група А");
        assertThat(s.byChat().get(0).n()).isEqualTo(2);
        // месенджери — загальні чати, розбивки за менеджерами немає
        assertThat(s.byManager()).isEmpty();
        var all = stats.compute(today.minusDays(1), today, ChatStatsService.CHAT_SOURCES);
        assertThat(all.byManager()).extracting(ChatStatsService.Row::n).containsExactly(2L); // Jira + Outlook — Марія


        assertThat(stats.allowedSources(m2, false)).containsExactly(Source.VIBER, Source.TELEGRAM, Source.WHATSAPP);
        assertThat(stats.allowedSources(m1, false)).contains(Source.OUTLOOK).doesNotContain(Source.JIRA);
        assertThat(stats.allowedSources(m1, true)).containsAll(ChatStatsService.CHAT_SOURCES);

        // Менеджер без напрямку не бачить Jira/Outlook
        mvc.perform(get("/chats").with(user("chat_m2").roles("USER"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Статистика по чатах")))
                .andExpect(content().string(containsString("Telegram")))
                .andExpect(content().string(not(containsString("support@company.ua"))))
                .andExpect(content().string(not(containsString("Outlook і Jira — відповідальні"))));
        mvc.perform(get("/chats").param("source", "OUTLOOK").with(user("chat_m2").roles("USER")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("бачать лише керівник відділу")))
                .andExpect(content().string(not(containsString("support@company.ua"))));

        // Відповідальна за Outlook бачить Outlook, але не Jira
        mvc.perform(get("/chats").param("source", "OUTLOOK").with(user("chat_m1").roles("USER")))
                .andExpect(status().isOk()).andExpect(content().string(containsString("support@company.ua")))
                .andExpect(content().string(containsString("Outlook і Jira — відповідальні")));
        mvc.perform(get("/chats").param("source", "TELEGRAM").with(user("chat_m1").roles("USER")))
                .andExpect(content().string(not(containsString("Outlook і Jira — відповідальні"))));
        mvc.perform(get("/chats").param("source", "JIRA").with(user("chat_m1").roles("USER")))
                .andExpect(content().string(containsString("бачать лише керівник відділу")));

        // Керівник бачить усе
        mvc.perform(get("/chats").with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("support@company.ua")))
                .andExpect(content().string(containsString("Jira Service Management")))
                .andExpect(content().string(containsString("Outlook і Jira — відповідальні")))
                .andExpect(content().string(containsString("Марія Чатова")));

        mvc.perform(get("/chats/export.xlsx").with(user("chat_m2").roles("USER"))).andExpect(status().isForbidden());
        mvc.perform(get("/chats/export.xlsx").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
    }
}
