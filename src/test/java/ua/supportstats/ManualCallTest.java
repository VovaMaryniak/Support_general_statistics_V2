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
import ua.supportstats.domain.Direction;
import ua.supportstats.domain.Source;
import ua.supportstats.repo.InteractionRepository;
import ua.supportstats.service.InteractionService;
import ua.supportstats.service.UserService;

/** Кнопка «Нова картка» на сторінці «Статистика дзвінків Binotel». */
@AutoConfigureMockMvc
class ManualCallTest extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired UserService users;
    @Autowired InteractionRepository repo;
    @Autowired InteractionService interactions;

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM interactions");
        jdbc.update("DELETE FROM app_users WHERE username IN ('man1', 'man2')");
    }

    @Test
    void managerCreatesCardManually() throws Exception {
        AppUser m1 = users.create("man1", "Марія Ручна", "password123", AppUser.Role.USER);
        users.create("man2", "Олег Інший", "password123", AppUser.Role.USER);
        var u1 = user("man1").roles("USER");
        // попереднє звернення з цього номера — дані клієнта підставляться
        interactions.upsert(Source.BINOTEL, "prev", Instant.now().minusSeconds(86400), i -> {
            i.setCustomerPhone("380671112233");
            i.setCustomerOrg("КНП «ЦПМСД №7»");
            i.setCustomerName("Коваль Ірина");
        });

        mvc.perform(get("/interactions").with(u1)).andExpect(content().string(containsString("href=\"/interactions/new\"")));
        mvc.perform(get("/interactions/new").with(u1)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Нова картка звернення")))
                .andExpect(content().string(org.hamcrest.Matchers.matchesPattern("(?s).*action=\"/interactions/new\".{0,200}name=\"_csrf\".*")));

        mvc.perform(post("/interactions/new").with(u1).with(csrf()).param("phone", "067 111 22 33").param("question", " "))
                .andExpect(flash().attribute("error", containsString("питання")))
                .andExpect(redirectedUrl("/interactions/new"));

        String url = mvc.perform(post("/interactions/new").with(u1).with(csrf()).param("phone", "067 111 22 33")
                        .param("customerPosition", "Сімейний лікар").param("question", "Не відкривається ЕМК")
                        .param("createdAt", "2026-12-20T10:15").param("durationMin", "4").param("direction", "IN"))
                .andExpect(flash().attribute("success", "Картку звернення створено"))
                .andReturn().getResponse().getRedirectedUrl();
        long id = Long.parseLong(url.replaceAll("^/interactions/(\\d+).*", "$1"));
        var it = repo.findById(id).orElseThrow();
        assertThat(it.getSource()).isEqualTo(Source.BINOTEL);
        assertThat(it.getChannel()).isEqualTo("Внесено вручну");
        assertThat(it.getDirection()).isEqualTo(Direction.IN);
        assertThat(it.getCustomerOrg()).isEqualTo("КНП «ЦПМСД №7»");
        assertThat(it.getCustomerName()).isEqualTo("Коваль Ірина");
        assertThat(it.getManagerUser().getId()).isEqualTo(m1.getId());
        assertThat(it.getDurationSec()).isEqualTo(240);
        assertThat(it.isCardMissing()).isFalse();

        mvc.perform(get("/interactions/" + id).with(u1))
                .andExpect(content().string(org.hamcrest.Matchers.matchesPattern("(?s).*action=\"/bugs/link\".{0,200}name=\"_csrf\".*")))
                .andExpect(content().string(containsString("Внесено вручну")))
                .andExpect(content().string(containsString("Видалити картку")));
        mvc.perform(get("/interactions?from=2026-12-01&q=ЕМК").with(u1)).andExpect(content().string(containsString("Не відкривається ЕМК")));

        // Видалити може лише менеджер картки або керівник; картки з Binotel — ні
        mvc.perform(post("/interactions/" + id + "/delete-manual").with(user("man2").roles("USER")).with(csrf()))
                .andExpect(flash().attribute("error", containsString("керівник")));
        long prev = repo.findBySourceAndExternalId(Source.BINOTEL, "prev").orElseThrow().getId();
        mvc.perform(post("/interactions/" + prev + "/delete-manual").with(user("admin").roles("ADMIN")).with(csrf()))
                .andExpect(flash().attribute("error", containsString("лише картку, створену вручну")));
        mvc.perform(post("/interactions/" + id + "/delete-manual").with(u1).with(csrf()))
                .andExpect(flash().attribute("success", "Картку видалено"));
        assertThat(repo.findById(id)).isEmpty();
    }
}
