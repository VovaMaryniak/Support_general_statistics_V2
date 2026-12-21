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

import ua.supportstats.domain.DirectoryItem.Kind;
import ua.supportstats.domain.Source;
import ua.supportstats.repo.DirectoryItemRepository;
import ua.supportstats.repo.InteractionRepository;
import ua.supportstats.service.DirectoryService;
import ua.supportstats.service.InteractionService;

/** Підпункти «Категорія користувача» і «Заклад, з якого звертаються» на сторінці категорій. */
@AutoConfigureMockMvc
class DirectoryTest extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired DirectoryItemRepository repo;
    @Autowired DirectoryService service;
    @Autowired InteractionService interactions;
    @Autowired InteractionRepository interactionRepo;

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM directory_items");
        jdbc.update("DELETE FROM interactions");
    }

    @Test
    void dictionariesFillRenameAndSuggestInCard() throws Exception {
        var admin = user("admin").roles("ADMIN");
        var it = interactions.upsert(Source.BINOTEL, "d1", Instant.now(), i -> {
            i.setCustomerOrg("КНП «ЦПМСД №1»");
            i.setCustomerPosition("Сімейний лікар");
        }).interaction();
        interactions.upsert(Source.TELEGRAM, "d2", Instant.now(), i -> {
            i.setCustomerOrg("  кнп «цпмсд №1» ");
            i.setCustomerPosition("Медична сестра");
        });

        // Вкладки на сторінці категорій
        mvc.perform(get("/categories").with(admin)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Категорія звернення")))
                .andExpect(content().string(containsString("Категорія користувача")))
                .andExpect(content().string(containsString("Заклад, з якого звертаються")));
        mvc.perform(get("/categories?tab=orgs").with(user("m").roles("USER"))).andExpect(status().isForbidden());

        // Заповнення зі звернень: однакові назви з різним регістром — один запис
        mvc.perform(get("/categories?tab=orgs").with(admin)).andExpect(content().string(containsString("У зверненнях є 1 значень")));
        mvc.perform(post("/categories/dict/orgs/fill").with(admin).with(csrf())).andExpect(flash().attribute("success", "Додано зі звернень: 1"));
        mvc.perform(post("/categories/dict/positions/fill").with(admin).with(csrf())).andExpect(flash().attribute("success", "Додано зі звернень: 2"));
        assertThat(service.all(Kind.ORG, "")).singleElement().satisfies(r -> assertThat(r.used()).isEqualTo(2));

        // Додавання і дублікати
        mvc.perform(post("/categories/dict/positions").with(admin).with(csrf()).param("name", "Реєстратор"))
                .andExpect(flash().attribute("success", containsString("Реєстратор")));
        mvc.perform(post("/categories/dict/positions").with(admin).with(csrf()).param("name", "реєстратор"))
                .andExpect(flash().attribute("error", containsString("вже є")));

        // Перейменування оновлює звернення
        long orgId = repo.findFirstByKindAndNameIgnoreCase(Kind.ORG, "кнп «цпмсд №1»").orElseThrow().getId();
        mvc.perform(post("/categories/dict/orgs/" + orgId).with(admin).with(csrf()).param("name", "КНП «Центр ПМСД №1»").param("active", "true"))
                .andExpect(flash().attribute("success", containsString("у зверненнях: 2")));
        assertThat(interactionRepo.findById(it.getId()).orElseThrow().getCustomerOrg()).isEqualTo("КНП «Центр ПМСД №1»");

        // Підказки в картці — лише активні
        long nurse = repo.findFirstByKindAndNameIgnoreCase(Kind.POSITION, "Медична сестра").orElseThrow().getId();
        mvc.perform(post("/categories/dict/positions/" + nurse).with(admin).with(csrf()).param("name", "Медична сестра"));
        mvc.perform(get("/interactions/" + it.getId()).with(user("m").roles("USER"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("<option value=\"КНП «Центр ПМСД №1»\">")))
                .andExpect(content().string(containsString("<option value=\"Реєстратор\">")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("<option value=\"Медична сестра\">"))));

        // Excel туди й назад без дублів; видалення не чіпає звернення
        byte[] x = mvc.perform(get("/categories/dict/positions/export.xlsx").with(admin)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        mvc.perform(multipart("/categories/dict/positions/import").file(new MockMultipartFile("file", "p.xlsx", "application/octet-stream", x))
                .with(admin).with(csrf())).andExpect(status().is3xxRedirection());
        assertThat(service.all(Kind.POSITION, "")).hasSize(3);
        mvc.perform(post("/categories/dict/orgs/" + orgId + "/delete").with(admin).with(csrf())).andExpect(flash().attribute("success", containsString("Видалено")));
        assertThat(interactionRepo.findById(it.getId()).orElseThrow().getCustomerOrg()).isEqualTo("КНП «Центр ПМСД №1»");
    }
}
