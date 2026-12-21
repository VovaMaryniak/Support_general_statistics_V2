package ua.supportstats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.Instruction;
import ua.supportstats.repo.InstructionRepository;
import ua.supportstats.service.InstructionService;
import ua.supportstats.service.UserService;

/** «Робота з інструкціями для користувачів МІС». */
@AutoConfigureMockMvc
class InstructionTest extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired UserService users;
    @Autowired InstructionService service;
    @Autowired InstructionRepository repo;

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM instructions");
        jdbc.update("DELETE FROM app_users WHERE username = 'ins.user'");
    }

    @Test
    void managersAddAndEditHeadDeletes() throws Exception {
        AppUser m = users.create("ins.user", "Оксана К.", "password123", AppUser.Role.USER);
        var manager = user("ins.user").roles("USER");
        mvc.perform(post("/instructions").with(manager).with(csrf()).param("title", "Створення направлення")
                        .param("url", "docs.google.com/document/d/1").param("responsibleId", "" + m.getId())
                        .param("editedOn", "2026-12-15").param("esoz", "ТВ ЕСОЗ v2.3"))
                .andExpect(redirectedUrl("/instructions")).andExpect(flash().attribute("success", containsString("додано")));
        Instruction i = repo.findAll().getFirst();
        assertThat(i.getUrl()).isEqualTo("https://docs.google.com/document/d/1");
        assertThat(i.getResponsibleLabel()).isEqualTo("Оксана К.");
        assertThat(i.getEditedOn()).isEqualTo(LocalDate.of(2026, 12, 15));

        mvc.perform(get("/instructions").with(manager)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Робота з інструкціями для користувачів МІС")))
                .andExpect(content().string(containsString("ТВ ЕСОЗ v2.3")))
                .andExpect(content().string(containsString("href=\"https://docs.google.com/document/d/1\"")));

        mvc.perform(post("/instructions").with(manager).with(csrf()).param("id", "" + i.getId()).param("title", "Створення направлення")
                        .param("url", "https://docs.google.com/document/d/1").param("responsibleId", "" + m.getId())
                        .param("editedOn", "2026-12-18").param("esoz", "ТВ ЕСОЗ v2.4"))
                .andExpect(flash().attribute("success", containsString("Зміни збережено")));
        assertThat(repo.findById(i.getId()).orElseThrow().getEsozRequirements()).isEqualTo("ТВ ЕСОЗ v2.4");

        // перейменування відповідального видно одразу
        users.update(m.getId(), null, "Оксана Кожушко", AppUser.Role.USER, true, "admin");
        assertThat(repo.findById(i.getId()).orElseThrow().getResponsibleLabel()).isEqualTo("Оксана Кожушко");

        mvc.perform(post("/instructions/" + i.getId() + "/delete").with(manager).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post("/instructions/" + i.getId() + "/delete").with(user("admin").roles("ADMIN")).with(csrf()))
                .andExpect(flash().attribute("success", containsString("видалено")));
        assertThat(repo.count()).isZero();
    }

    @Test
    void onlyWebLinksAndExcelRoundTrip() throws Exception {
        AppUser m = users.create("ins.user", "Марія", "password123", AppUser.Role.USER);
        assertThatThrownBy(() -> service.create(new InstructionService.Form("X", "javascript:alert(1)", m.getId(), LocalDate.now(), ""), m))
                .hasMessageContaining("Невірне посилання");
        assertThatThrownBy(() -> service.create(new InstructionService.Form("X", "https://a.ua", null, LocalDate.now(), ""), m))
                .hasMessageContaining("відповідального");

        service.create(new InstructionService.Form("Е-рецепт", "https://wiki.example.com/r", m.getId(), LocalDate.of(2026, 11, 20), "ТВ v2.2"), m);
        byte[] file = service.export("", null);
        var again = service.importFile(new ByteArrayInputStream(file), m);
        assertThat(again.created()).isZero();
        assertThat(again.skipped()).isEqualTo(1);
        assertThat(repo.count()).isEqualTo(1);
        mvc.perform(get("/instructions/export.xlsx").with(user("ins.user").roles("USER"))).andExpect(status().isForbidden());
        mvc.perform(get("/instructions/export.xlsx").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
    }
}
