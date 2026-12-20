package ua.supportstats;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/** Кнопка «Отримати інформацію з джерела»: неактивна, поки API джерела не підключене. */
@AutoConfigureMockMvc
class SyncPageTest extends IntegrationTestBase {
    @Autowired MockMvc mvc;

    @Test
    void fetchButtonsAreDisabledUntilApiConnected() throws Exception {
        String html = mvc.perform(get("/sync").with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Отримати інформацію з джерела")))
                .andExpect(content().string(containsString("автоматично <strong>щохвилини</strong>")))
                .andExpect(content().string(containsString("Кнопка стане активною, коли буде підключене API")))
                .andReturn().getResponse().getContentAsString();
        int disabled = html.split("disabled aria-disabled=\"true\"", -1).length - 1;
        org.assertj.core.api.Assertions.assertThat(disabled).isEqualTo(6);
        mvc.perform(get("/sync").with(user("u").roles("USER"))).andExpect(status().isForbidden());
    }
}
