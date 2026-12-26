package ua.supportstats;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** Власні сторінки помилок 401, 403, 404, 419, 422, 500, 501, 502, 503, 504. */
@AutoConfigureMockMvc
class ErrorPagesTest extends IntegrationTestBase {
    @Autowired MockMvc mvc;

    @Test
    void errorPages() throws Exception {
        var u = user("u").roles("USER");
        var admin = user("admin").roles("ADMIN");
        // сторінку помилки рендерить /error після sendError
        mvc.perform(get("/error").with(u).accept(MediaType.TEXT_HTML)
                        .requestAttr("jakarta.servlet.error.status_code", 404).requestAttr("jakarta.servlet.error.request_uri", "/nope"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("Сторінку не знайдено")))
                .andExpect(content().string(containsString("/nope")));
        mvc.perform(get("/error").with(u).accept(MediaType.TEXT_HTML).requestAttr("jakarta.servlet.error.status_code", 419))
                .andExpect(status().is(419)).andExpect(content().string(containsString("Сесія застаріла")));
        mvc.perform(get("/error").with(u).accept(MediaType.TEXT_HTML).requestAttr("jakarta.servlet.error.status_code", 500))
                .andExpect(status().isInternalServerError()).andExpect(content().string(containsString("Код помилки")));
        mvc.perform(get("/error").with(u).accept(MediaType.TEXT_HTML).requestAttr("jakarta.servlet.error.status_code", 503))
                .andExpect(status().isServiceUnavailable()).andExpect(content().string(containsString("Автоматичне оновлення")));
        // JSON для запитів зі скриптів
        mvc.perform(get("/error").with(u).accept(MediaType.APPLICATION_JSON).requestAttr("jakarta.servlet.error.status_code", 422))
                .andExpect(status().is(422)).andExpect(jsonPath("$.error").value("Дані не вдалося обробити"));

        // CSRF-токен застарів — 419; доступ лише для керівника — 403
        mvc.perform(post("/notes").with(u).param("title", "x")).andExpect(status().is(419));
        mvc.perform(get("/users").with(u)).andExpect(status().isForbidden());
        // fetch без входу — 401 замість переходу на сторінку входу; звичайна сторінка — на вхід
        mvc.perform(get("/notes/due").accept(MediaType.APPLICATION_JSON)).andExpect(status().isUnauthorized());
        mvc.perform(get("/interactions")).andExpect(status().is3xxRedirection());

        // Перегляд дизайну — лише керівник
        for (int code : new int[]{401, 403, 404, 419, 422, 500, 501, 502, 503, 504}) {
            mvc.perform(get("/errors/" + code).with(admin)).andExpect(status().isOk())
                    .andExpect(content().string(containsString("err-code")));
        }
        mvc.perform(get("/errors/404").with(u)).andExpect(status().isForbidden());
    }
}
