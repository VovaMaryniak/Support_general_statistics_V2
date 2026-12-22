package ua.supportstats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Instant;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.Bug;
import ua.supportstats.domain.Source;
import ua.supportstats.repo.BugClientRepository;
import ua.supportstats.repo.BugRepository;
import ua.supportstats.service.BugService;
import ua.supportstats.service.InteractionService;
import ua.supportstats.service.UserService;

/** «Баги та фідбек»: клієнти з багом, позначка фідбеку після виправлення, права, Excel. */
@AutoConfigureMockMvc
class BugTest extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired UserService users;
    @Autowired BugRepository bugs;
    @Autowired BugClientRepository clients;
    @Autowired BugService service;
    @Autowired InteractionService interactions;

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM bugs");
        jdbc.update("DELETE FROM app_users WHERE username IN ('bug_m1', 'bug_m2')");
    }

    @Test
    void clientsFeedbackAndPermissions() throws Exception {
        users.create("bug_m1", "Марія Багова", "password123", AppUser.Role.USER);
        users.create("bug_m2", "Олег Інший", "password123", AppUser.Role.USER);
        var m1 = user("bug_m1").roles("USER");
        var m2 = user("bug_m2").roles("USER");
        var admin = user("admin").roles("ADMIN");

        // Менеджер створює баг
        mvc.perform(post("/bugs").with(m1).with(csrf()).param("title", "Помилка 422 при відправці епізоду")
                .param("trackerUrl", "jira.example.ua/browse/MIS-1")).andExpect(status().is3xxRedirection());
        Bug b = bugs.findFirstByTitleIgnoreCase("Помилка 422 при відправці епізоду").orElseThrow();
        assertThat(b.getTrackerUrl()).isEqualTo("https://jira.example.ua/browse/MIS-1");
        mvc.perform(post("/bugs").with(m1).with(csrf()).param("title", " ")).andExpect(flash().attribute("error", containsString("назві")));

        // Клієнт вручну і клієнт з картки дзвінка
        mvc.perform(post("/bugs/" + b.getId() + "/clients").with(m1).with(csrf()).param("org", "КНП «Центр ПМСД №1»")
                .param("name", "Ткаченко Петро").param("phone", "067 111 22 33").param("channel", "Telegram")
                .param("reportedOn", "2026-12-18")).andExpect(flash().attribute("success", "Клієнта додано"));
        mvc.perform(post("/bugs/" + b.getId() + "/clients").with(m1).with(csrf()).param("org", "КНП «Центр ПМСД №1»")
                .param("name", "Ткаченко Петро").param("phone", "+380671112233")).andExpect(flash().attribute("error", containsString("уже є")));
        var call = interactions.upsert(Source.BINOTEL, "c1", Instant.now(), it -> {
            it.setCustomerOrg("Амбулаторія с. Петрівка");
            it.setCustomerName("Мороз Тетяна");
            it.setCustomerPhone("380501234567");
            it.setQuestion("Не відправляється епізод");
        }).interaction();
        mvc.perform(post("/bugs/link").with(m2).with(csrf()).param("interactionId", "" + call.getId()).param("bugId", "" + b.getId()))
                .andExpect(redirectedUrl("/interactions/" + call.getId()));
        mvc.perform(post("/bugs/link").with(m2).with(csrf()).param("interactionId", "" + call.getId()).param("bugId", "" + b.getId()))
                .andExpect(flash().attribute("error", containsString("вже прив'язане")));
        mvc.perform(get("/interactions/" + call.getId()).with(m1)).andExpect(content().string(containsString("Помилка 422 при відправці епізоду")));

        b = service.get(b.getId());
        assertThat(b.getClients()).hasSize(2);
        var fromCall = b.getClients().stream().filter(c -> c.getInteraction() != null).findFirst().orElseThrow();
        var manual = b.getClients().stream().filter(c -> c.getInteraction() == null).findFirst().orElseThrow();
        assertThat(fromCall.getCustomerName()).isEqualTo("Мороз Тетяна");
        assertThat(fromCall.getChannel()).isEqualTo(Source.BINOTEL.getLabel());
        assertThat(manual.getPhone()).isEqualTo("380671112233");

        // Поки не виправлено — фідбек нікому не потрібен
        assertThat(service.pendingFeedback()).isZero();
        mvc.perform(post("/bugs/" + b.getId() + "/status").with(m1).with(csrf()).param("status", "FIXED")
                .param("fixNote", "у версії 3.14 епізоди відправляються"))
                .andExpect(flash().attribute("success", containsString("Повідомте клієнтів: 2")));
        assertThat(service.pendingFeedback()).isEqualTo(2);
        mvc.perform(get("/bugs").with(m2)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Виправлено · потрібен фідбек")))
                .andExpect(content().string(containsString("Повідомлено 0 з 2")));
        mvc.perform(get("/bugs/" + b.getId()).with(m2)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Добрий день, Мороз Тетяна! Ви зверталися до технічної підтримки МІС"
                        + " щодо проблеми «Помилка 422 при відправці епізоду». Повідомляємо, що її виправлено: у версії 3.14 епізоди відправляються.")))
                .andExpect(content().string(containsString("Надіслати всім автоматично")));

        // Не додзвонились (спроби рахуються) і «Очікуємо фідбек» — проміжні стани, фідбек ще потрібен
        mvc.perform(post("/bugs/clients/" + fromCall.getId() + "/notified").with(m2).with(csrf()).param("state", "NO_ANSWER"))
                .andExpect(flash().attribute("success", containsString("не додзвонились до клієнта (1 спроба)")));
        mvc.perform(post("/bugs/clients/" + fromCall.getId() + "/notified").with(m2).with(csrf()).param("state", "NO_ANSWER")
                .param("note", "передзвонити після 14:00")).andExpect(flash().attribute("success", containsString("2 спроби")));
        var na = clients.findById(fromCall.getId()).orElseThrow();
        assertThat(na.getFeedbackState()).isEqualTo(ua.supportstats.domain.BugClient.FeedbackState.NO_ANSWER);
        assertThat(na.getAttempts()).isEqualTo(2);
        assertThat(na.isNotified()).isFalse();
        assertThat(service.pendingFeedback()).isEqualTo(2);
        mvc.perform(get("/bugs/" + b.getId()).with(m1)).andExpect(content().string(containsString("Не додзвонились · 2 спроби")))
                .andExpect(content().string(containsString("«передзвонити після 14:00»")))
                .andExpect(content().string(containsString("не додзвонились: 1")));
        mvc.perform(post("/bugs/clients/" + fromCall.getId() + "/notified").with(m2).with(csrf()).param("state", "WAITING").param("via", "Viber"))
                .andExpect(flash().attribute("success", containsString("очікуємо фідбек")));
        mvc.perform(get("/bugs").with(m1)).andExpect(content().string(containsString("очікуємо: 1")));
        mvc.perform(post("/bugs/clients/" + fromCall.getId() + "/notified").with(m2).with(csrf()).param("state", "NONE"));
        assertThat(clients.findById(fromCall.getId()).orElseThrow().getAttempts()).isZero();

        // Позначаємо фідбек
        mvc.perform(post("/bugs/clients/" + manual.getId() + "/notified").with(m2).with(csrf()).param("via", "Telegram"))
                .andExpect(flash().attribute("success", containsString("фідбек надано")));
        var marked = clients.findById(manual.getId()).orElseThrow();
        assertThat(marked.isNotified()).isTrue();
        assertThat(marked.getNotifiedVia()).isEqualTo("Telegram");
        assertThat(service.pendingFeedback()).isEqualTo(1);
        mvc.perform(post("/bugs/clients/" + manual.getId() + "/notified").with(m2).with(csrf()).param("done", "false"));
        assertThat(service.pendingFeedback()).isEqualTo(2);
        mvc.perform(post("/bugs/" + b.getId() + "/notify-all").with(m1).with(csrf()).param("via", "Телефон"))
                .andExpect(flash().attribute("success", containsString("2")));
        assertThat(service.pendingFeedback()).isZero();

        // Права: прибрати клієнта — керівник або той, хто додав; видалити баг — лише керівник
        mvc.perform(post("/bugs/clients/" + fromCall.getId() + "/delete").with(m1).with(csrf()))
                .andExpect(flash().attribute("error", containsString("керівник відділу або той, хто його додав")));
        mvc.perform(post("/bugs/" + b.getId() + "/delete").with(m1).with(csrf())).andExpect(status().isForbidden());

        // Excel: експорт і повторний імпорт не створюють дублів; новий баг з файлу створюється
        mvc.perform(get("/bugs/export.xlsx").with(m1)).andExpect(status().isForbidden()); // Excel — лише керівник відділу
        byte[] x = mvc.perform(get("/bugs/export.xlsx").with(admin)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        mvc.perform(multipart("/bugs/import").file(new MockMultipartFile("file", "b.xlsx", "application/octet-stream", x)).with(m1).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(multipart("/bugs/import").file(new MockMultipartFile("file", "b.xlsx", "application/octet-stream", x)).with(admin).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(clients.count()).isEqualTo(2);
        assertThat(bugs.count()).isEqualTo(1);

        mvc.perform(post("/bugs/clients/" + fromCall.getId() + "/delete").with(m2).with(csrf()))
                .andExpect(flash().attribute("success", containsString("прибрано")));
        mvc.perform(post("/bugs/" + b.getId() + "/delete").with(admin).with(csrf())).andExpect(flash().attribute("success", containsString("видалено")));
        assertThat(bugs.count()).isZero();
    }
}
