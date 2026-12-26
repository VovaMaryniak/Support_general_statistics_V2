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

    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Test
    void quickFillFromList() throws Exception {
        var r = interactions.upsert(Source.BINOTEL, "q1", Instant.now(), it -> {
            it.setStatus("answered");
            it.setCustomerPhone("380501112233");
        }, null, false);
        long id = r.interaction().getId();
        var u = user("u").roles("USER");
        mvc.perform(get("/interactions").param("view", "nocard").with(u)).andExpect(status().isOk())
                .andExpect(content().string(containsString("data-qf-open")))
                .andExpect(content().string(containsString("Заповнити")))
                .andExpect(content().string(containsString("Зберегти і наступний")));
        jdbc.update("insert into categories(name) values ('Швидка категорія') on conflict do nothing");
        Long cat = jdbc.queryForObject("select id from categories where name = 'Швидка категорія'", Long.class);
        String auditSql = "select count(*) from audit_log where module = 'INTERACTIONS' and entity_id = ? and message = 'Зміни збережено'";
        int auditBefore = jdbc.queryForObject(auditSql, Integer.class, id);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/interactions/" + id + "/quick")
                        .with(u).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
                        .param("question", "Не працює \"КЕП\"").param("categoryId", String.valueOf(cat)).param("customerName", "Іваненко"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.cardMissing").value(false))
                .andExpect(jsonPath("$.question").value("Не працює \"КЕП\""));
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject("select question from interactions where id = ?", String.class, id))
                .isEqualTo("Не працює \"КЕП\"");
        // зміни потрапляють в історію
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(auditSql, Integer.class, id)).isEqualTo(auditBefore + 1);
        // без CSRF — відмова (419: сесія застаріла)
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/interactions/" + id + "/quick").with(u)
                .param("question", "x")).andExpect(status().is(419));
    }

    @Test
    void batchFill() throws Exception {
        long a = interactions.upsert(Source.BINOTEL, "bt1", Instant.now(), it -> it.setStatus("answered"), null, false).interaction().getId();
        long b = interactions.upsert(Source.BINOTEL, "bt2", Instant.now(), it -> it.setStatus("answered"), null, false).interaction().getId();
        long c = interactions.upsert(Source.BINOTEL, "bt3", Instant.now(), it -> it.setStatus("answered"), null, false).interaction().getId();
        long d = interactions.upsert(Source.BINOTEL, "bt4", Instant.now(), it -> it.setStatus("answered"), null, false).interaction().getId();
        jdbc.update("insert into categories(name) values ('Пакетна') on conflict do nothing");
        Long cat = jdbc.queryForObject("select id from categories where name = 'Пакетна'", Long.class);
        var u = user("u").roles("USER");
        mvc.perform(get("/interactions/batch").with(u)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Пакетне заповнення карток")))
                .andExpect(content().string(containsString("name=\"q_" + a + "\"")));
        // d тим часом заповнив хтось інший — не перезаписуємо
        jdbc.update("update interactions set question = 'Вже заповнено' where id = ?", d);
        String before = jdbc.queryForObject("select count(*) from audit_log where message = 'Картку заповнено (пакетне заповнення)'", Integer.class).toString();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/interactions/batch").with(u)
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
                        .param("ids", a + "," + b + "," + c + "," + d)
                        .param("q_" + a, "Питання А").param("cat_" + b, String.valueOf(cat)).param("c_" + c, "лише коментар")
                        .param("q_" + d, "Перезапис").param("back", "//evil.com"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/interactions/batch"))
                .andExpect(flash().attribute("success", containsString("Збережено 2 картки")))
                .andExpect(flash().attribute("success", containsString("1 вже заповнили інші")))
                .andExpect(flash().attribute("batchErrors", org.hamcrest.Matchers.hasSize(1)));
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject("select question from interactions where id = ?", String.class, a)).isEqualTo("Питання А");
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject("select category_id from interactions where id = ?", Long.class, b)).isEqualTo(cat);
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject("select question from interactions where id = ?", String.class, c)).isEmpty();
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject("select question from interactions where id = ?", String.class, d)).isEqualTo("Вже заповнено");
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject("select count(*) from audit_log where message = 'Картку заповнено (пакетне заповнення)'", Integer.class))
                .isEqualTo(Integer.parseInt(before) + 2);
    }
}
