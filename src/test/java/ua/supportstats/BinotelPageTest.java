package ua.supportstats;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import ua.supportstats.domain.Source;
import ua.supportstats.service.InteractionService;

/** Сторінка «Статистика дзвінків Binotel» показує лише дзвінки, з фільтром за лінією. */
@AutoConfigureMockMvc
class BinotelPageTest extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired InteractionService interactions;

    @Test
    void onlyBinotelCalls() throws Exception {
        interactions.upsert(Source.BINOTEL, "b1", Instant.now(), it -> { it.setChatId("Основна лінія"); it.setQuestion("Питання з дзвінка 1"); }, null, false);
        interactions.upsert(Source.BINOTEL, "b2", Instant.now(), it -> { it.setChatId("Лінія підтримки"); it.setQuestion("Питання з дзвінка 2"); }, null, false);
        interactions.upsert(Source.JIRA, "j1", Instant.now(), it -> it.setQuestion("Питання з Jira"), null, false);
        interactions.upsert(Source.TELEGRAM, "t1", Instant.now(), it -> it.setQuestion("Питання з Telegram"), null, false);
        var u = user("u").roles("USER");

        mvc.perform(get("/interactions").with(u)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Статистика дзвінків Binotel")))
                .andExpect(content().string(containsString("Джерела даних")))
                .andExpect(content().string(containsString("API не підключено")))
                .andExpect(content().string(containsString("автоматично щохвилини")))
                .andExpect(content().string(containsString("Питання з дзвінка 1")))
                .andExpect(content().string(containsString("Питання з дзвінка 2")))
                .andExpect(content().string(not(containsString("Питання з Jira"))))
                .andExpect(content().string(not(containsString("Питання з Telegram"))));
        // навіть якщо в посиланні інше джерело — показуються лише дзвінки
        mvc.perform(get("/interactions").param("source", "JIRA").with(u))
                .andExpect(content().string(not(containsString("Питання з Jira"))));
        mvc.perform(get("/interactions").param("line", "Основна лінія").with(u))
                .andExpect(content().string(containsString("Питання з дзвінка 1")))
                .andExpect(content().string(not(containsString("Питання з дзвінка 2"))));
        interactions.upsert(Source.BINOTEL, "out1", Instant.now(), it -> {
            it.setDirection(ua.supportstats.domain.Direction.OUT);
            it.setQuestion("Передзвін");
        }, null, false);
        mvc.perform(get("/export.xlsx").param("source", "BINOTEL").with(u)).andExpect(status().isForbidden()); // лише керівник
        byte[] x = mvc.perform(get("/export.xlsx").param("source", "BINOTEL").with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("dzvinky_binotel_")))
                .andReturn().getResponse().getContentAsByteArray();
        try (var wb = org.apache.poi.ss.usermodel.WorkbookFactory.create(new java.io.ByteArrayInputStream(x))) {
            var sh = wb.getSheetAt(0);
            org.assertj.core.api.Assertions.assertThat(sh.getSheetName()).isEqualTo("Дзвінки");
            var head = new java.util.ArrayList<String>();
            sh.getRow(0).forEach(c -> head.add(c.getStringCellValue()));
            org.assertj.core.api.Assertions.assertThat(head).containsExactly("Дата і час", "Заклад", "ПІБ", "Посада", "Питання",
                    "Коментар", "Категорія", "Менеджер", "Телефон");
            org.assertj.core.api.Assertions.assertThat(sh.getLastRowNum()).isEqualTo(2); // 2 вхідні, без вихідного
            org.assertj.core.api.Assertions.assertThat(wb.getSheet("Звернення")).isNull();
        }
    }
}
