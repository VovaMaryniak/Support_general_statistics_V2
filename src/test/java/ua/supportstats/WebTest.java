package ua.supportstats;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import ua.supportstats.domain.CallStatus;
import ua.supportstats.domain.Source;
import ua.supportstats.repo.InteractionRepository;
import ua.supportstats.service.InteractionService;

@AutoConfigureMockMvc
class WebTest extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired InteractionService interactions;
    @Autowired InteractionRepository repo;

    @Test
    void anonymousIsRedirectedToLogin() throws Exception {
        mvc.perform(get("/")).andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/login"));
    }

    @Test
    void missingFaviconDoesNotHijackRedirectAfterLogin() throws Exception {
        var session = new org.springframework.mock.web.MockHttpSession();
        mvc.perform(get("/favicon.ico").session(session)).andExpect(status().isNotFound());
        mvc.perform(post("/login").session(session).with(csrf())
                        .param("username", "admin").param("password", "test-admin-pass"))
                .andExpect(redirectedUrl("/"));
    }

    @Test
    void bootstrapAdminCanLogIn() throws Exception {
        mvc.perform(formLogin("/login").user("admin").password("test-admin-pass"))
                .andExpect(authenticated().withUsername("admin"));
    }

    @Test
    void pagesRenderForUser() throws Exception {
        var it = interactions.upsert(Source.BINOTEL, "1", Instant.now(), i -> i.setStatus(CallStatus.ANSWERED)).interaction();
        for (String url : new String[]{"/", "/interactions", "/interactions?view=nocard", "/interactions/" + it.getId(), "/profile"}) {
            mvc.perform(get(url).with(user("u").roles("USER"))).andExpect(status().isOk())
                    .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Імпорт Excel"))));
        }
        // Швидкі періоди однакові на «Огляді», «Дзвінках Binotel» і «Статистиці по чатах»; за замовчуванням — «1 місяць»
        for (String url : new String[]{"/", "/interactions", "/chats"}) {
            String html = mvc.perform(get(url).with(user("u").roles("USER"))).andReturn().getResponse().getContentAsString();
            org.assertj.core.api.Assertions.assertThat(html).contains("Сьогодні", "Вчора", "7 днів", "14 днів", "3 місяці",
                    "6 місяців", "9 місяців", "1 рік").doesNotContain("Цей тиждень", "Минулий місяць", "Цей рік")
                    .containsPattern("chip active\"[^>]*>1 місяць<");
        }
        // Імпорт Excel — лише для керівника відділу
        mvc.perform(get("/import").with(user("u").roles("USER"))).andExpect(status().isForbidden());
        mvc.perform(get("/import/template.xlsx").with(user("u").roles("USER"))).andExpect(status().isForbidden());
        mvc.perform(get("/import").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
        // Експорт Excel — теж лише для керівника відділу; менеджер не бачить кнопок
        mvc.perform(get("/export.xlsx").with(user("u").roles("USER"))).andExpect(status().isForbidden());
        mvc.perform(get("/").with(user("u").roles("USER"))).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("export.xlsx"))));
        mvc.perform(get("/export.xlsx").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString(".xlsx")));
    }

    @Test
    void adminPagesForbiddenForUser() throws Exception {
        mvc.perform(get("/users").with(user("u").roles("USER"))).andExpect(status().isForbidden());
        mvc.perform(get("/sync").with(user("u").roles("USER"))).andExpect(status().isForbidden());
        mvc.perform(get("/users").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
        mvc.perform(get("/sync").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
    }

    @Test
    void fillingCardRemovesCallFromNoCardList() throws Exception {
        var it = interactions.upsert(Source.BINOTEL, "1", Instant.now(), i -> i.setStatus(CallStatus.ANSWERED)).interaction();
        mvc.perform(post("/interactions/" + it.getId()).with(user("u").roles("USER")).with(csrf())
                        .param("question", "Не друкує чек").param("newCategory", "Налаштування"))
                .andExpect(status().is3xxRedirection());
        var saved = repo.findById(it.getId()).orElseThrow();
        org.assertj.core.api.Assertions.assertThat(saved.getQuestion()).isEqualTo("Не друкує чек");
        org.assertj.core.api.Assertions.assertThat(saved.isCardMissing()).isFalse();
        // Звичайний користувач не створює категорії з картки — лише адміністратор у довіднику
        org.assertj.core.api.Assertions.assertThat(saved.getCategory()).isNull();
    }
}
