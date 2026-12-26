package ua.supportstats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/** CSS/JS мають адресу з хешем вмісту і кешуються браузером на рік; сторінки з даними — не кешуються. */
@AutoConfigureMockMvc
class StaticResourcesTest extends IntegrationTestBase {
    @Autowired MockMvc mvc;

    @Test
    void versionedAndCached() throws Exception {
        String html = mvc.perform(get("/").with(user("u").roles("USER"))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andReturn().getResponse().getContentAsString();
        var m = Pattern.compile("/css/app-[0-9a-f]{32}\\.css").matcher(html);
        assertThat(m.find()).as("посилання на CSS з хешем").isTrue();
        assertThat(html).containsPattern("/js/app-[0-9a-f]{32}\\.js");
        mvc.perform(get(m.group())).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("max-age=31536000")));
    }
}
