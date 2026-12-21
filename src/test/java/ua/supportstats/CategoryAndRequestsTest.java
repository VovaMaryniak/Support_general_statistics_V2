package ua.supportstats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import java.time.Instant;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.BaRequest;
import ua.supportstats.domain.CallStatus;
import ua.supportstats.domain.Source;
import ua.supportstats.repo.BaRequestRepository;
import ua.supportstats.repo.CategoryRepository;
import ua.supportstats.service.InteractionService;
import ua.supportstats.service.UserService;

@AutoConfigureMockMvc
class CategoryAndRequestsTest extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired CategoryRepository categories;
    @Autowired BaRequestRepository requests;
    @Autowired UserService users;
    @Autowired InteractionService interactions;

    @AfterEach
    void dropUsers() {
        jdbc.update("DELETE FROM ba_requests");
        jdbc.update("DELETE FROM app_users WHERE username IN ('mgr.one', 'mgr.two')");
    }

    @Test
    void adminManagesCategories() throws Exception {
        mvc.perform(get("/categories").with(user("u").roles("USER"))).andExpect(status().isForbidden());
        mvc.perform(post("/categories").with(user("u").roles("USER")).with(csrf()).param("name", "X"))
                .andExpect(status().isForbidden());

        var admin = user("admin").roles("ADMIN");
        mvc.perform(post("/categories").with(admin).with(csrf()).param("name", "  Звіти   та аналітика "))
                .andExpect(flash().attribute("success", containsString("Звіти та аналітика")));
        mvc.perform(post("/categories").with(admin).with(csrf()).param("name", "звіти та аналітика"))
                .andExpect(flash().attribute("error", containsString("вже існує")));
        var cat = categories.findByNameIgnoreCase("Звіти та аналітика").orElseThrow();
        mvc.perform(get("/categories").with(admin)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Звіти та аналітика")));

        // Вимкнена категорія зникає з картки нового дзвінка, але лишається в довіднику
        mvc.perform(post("/categories/" + cat.getId()).with(admin).with(csrf()).param("name", "Звіти"))
                .andExpect(flash().attribute("success", "Зміни збережено"));
        assertThat(categories.findById(cat.getId()).orElseThrow().isActive()).isFalse();
        var it = interactions.upsert(Source.BINOTEL, "c1", Instant.now(), i -> i.setStatus(CallStatus.ANSWERED)).interaction();
        mvc.perform(get("/interactions/" + it.getId()).with(user("u").roles("USER")))
                .andExpect(status().isOk()).andExpect(content().string(not(containsString(">Звіти<"))));

        mvc.perform(post("/categories/" + cat.getId() + "/delete").with(admin).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(categories.findById(cat.getId())).isEmpty();
    }

    @Test
    void managersSeeAllRequestsButChangeOnlyOwn() throws Exception {
        users.create("mgr.one", "Катерина Вітик", "password123", AppUser.Role.USER);
        users.create("mgr.two", "Марія Пиндик", "password123", AppUser.Role.USER);
        var one = user("mgr.one").roles("USER");
        var two = user("mgr.two").roles("USER");

        mvc.perform(post("/requests").with(one).with(csrf())
                        .param("establishment", "КНП «Лікарня №1»").param("contactPerson", "Іван Петренко, головний лікар")
                        .param("text", "Додати звіт по відвідуваннях"))
                .andExpect(flash().attribute("success", containsString("Запит додано")));
        mvc.perform(post("/requests").with(one).with(csrf()).param("establishment", "").param("text", "x"))
                .andExpect(flash().attribute("error", containsString("заклад")));
        var r = requests.findAll().getFirst();
        assertThat(r.getStatus()).isEqualTo(BaRequest.Status.NEW);

        mvc.perform(get("/requests").with(one)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Додати звіт по відвідуваннях")));
        // інший менеджер відділу бачить запит, але без кнопок зміни
        mvc.perform(get("/requests").with(two)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Додати звіт по відвідуваннях")))
                .andExpect(content().string(containsString("Катерина Вітик")))
                .andExpect(content().string(not(containsString("/requests/" + r.getId() + "/status"))));
        mvc.perform(get("/requests?manager=me").with(two)).andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Додати звіт по відвідуваннях"))));
        mvc.perform(post("/requests/" + r.getId() + "/status").with(two).with(csrf()).param("status", "REJECTED"))
                .andExpect(flash().attribute("error", containsString("власні")));

        mvc.perform(post("/requests/" + r.getId() + "/status").with(one).with(csrf()).param("status", "ACCEPTED"))
                .andExpect(flash().attribute("success", containsString("Прийнято")));
        var saved = requests.findById(r.getId()).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(BaRequest.Status.ACCEPTED);
        assertThat(saved.getDecidedAt()).isNotNull();

        mvc.perform(post("/requests/" + r.getId()).with(one).with(csrf())
                        .param("establishment", "КНП «Лікарня №1»").param("text", "Додати звіт по відвідуваннях")
                        .param("status", "REJECTED").param("decisionComment", "Вже є в плані на Q3"))
                .andExpect(status().is3xxRedirection());
        saved = requests.findById(r.getId()).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(BaRequest.Status.REJECTED);
        assertThat(saved.getDecisionComment()).isEqualTo("Вже є в плані на Q3");

        // Менеджер бачить, хто зафіксував запит
        mvc.perform(get("/requests").with(one)).andExpect(content().string(containsString("Зафіксував(-ла)")));

        // Excel: «Лише мої» — свої запити, без фільтра — усі
        mvc.perform(post("/requests").with(two).with(csrf()).param("establishment", "Амбулаторія с. Зелене").param("text", "Друк направлень"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get("/requests/export.xlsx").with(one)).andExpect(status().isForbidden()); // Excel — лише керівник відділу
        var xlsOne = mvc.perform(get("/requests/export.xlsx?manager=" + users.byUsername("mgr.one").getId()).with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString(".xlsx"))).andReturn().getResponse().getContentAsByteArray();
        try (var wb = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(xlsOne))) {
            var sh = wb.getSheet("Запити");
            assertThat(sh.getLastRowNum()).isEqualTo(1);
            assertThat(sh.getRow(1).getCell(2).getStringCellValue()).isEqualTo("КНП «Лікарня №1»");
            assertThat(sh.getRow(1).getCell(6).getStringCellValue()).isEqualTo("Катерина Вітик"); // отримала запит
            assertThat(sh.getRow(1).getCell(7).getStringCellValue()).isEqualTo("Катерина Вітик");
            assertThat(sh.getRow(1).getCell(8).getStringCellValue()).isEqualTo("Відхилено в результаті обговорення з БА");
            assertThat(sh.getRow(1).getCell(10).getStringCellValue()).isEqualTo("Вже є в плані на Q3");
        }
        var xlsAll = mvc.perform(get("/requests/export.xlsx").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (var wb = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(xlsAll))) {
            assertThat(wb.getSheet("Запити").getLastRowNum()).isEqualTo(2);
            assertThat(wb.getSheet("Підсумок").getRow(3).getCell(1).getNumericCellValue()).isEqualTo(2.0);
        }

        // Адміністратор бачить запити всіх менеджерів і фільтрує за статусом
        mvc.perform(get("/requests?status=REJECTED").with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Додати звіт по відвідуваннях")))
                .andExpect(content().string(containsString("Катерина Вітик")));
        mvc.perform(get("/requests?status=ACCEPTED&q=звіт").with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Нічого не знайдено")));

        // Дата звернення, телефон ініціатора, менеджер, який отримав запит; статус «На розгляді в БА»
        long twoId = users.byUsername("mgr.two").getId();
        mvc.perform(post("/requests").with(one).with(csrf()).param("establishment", "КНП «ЦПМСД №2»").param("text", "Масовий друк декларацій")
                        .param("requestDate", "2026-12-15").param("phone", "067 123 45 67").param("receiverId", "" + twoId))
                .andExpect(flash().attribute("success", containsString("Очікує обговорення з БА")));
        var d = requests.findAll().stream().filter(x -> x.getText().equals("Масовий друк декларацій")).findFirst().orElseThrow();
        assertThat(d.getRequestDate()).isEqualTo(java.time.LocalDate.of(2026, 12, 15));
        assertThat(d.getInitiatorPhone()).isEqualTo("380671234567");
        assertThat(d.getReceiverName()).isEqualTo(users.byUsername("mgr.two").getDisplayName());
        assertThat(d.getManagerName()).isEqualTo("Катерина Вітик");
        mvc.perform(post("/requests/" + d.getId() + "/status").with(one).with(csrf()).param("status", "IN_REVIEW"))
                .andExpect(flash().attribute("success", containsString("На розгляді в БА")));
        assertThat(requests.findById(d.getId()).orElseThrow().getDecidedAt()).isNull();
        mvc.perform(get("/requests?q=1234567").with(two)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Масовий друк декларацій")))
                .andExpect(content().string(containsString("+380 67 123 45 67")))
                .andExpect(content().string(containsString("15.12.2026")))
                .andExpect(content().string(not(containsString("Додати звіт по відвідуваннях"))));
        mvc.perform(get("/requests?manager=me").with(two)) // отримав запит — бачить його в «Лише мої»
                .andExpect(content().string(containsString("Масовий друк декларацій")));
        mvc.perform(post("/requests").with(one).with(csrf()).param("establishment", "X").param("text", "Y").param("phone", "12"))
                .andExpect(flash().attribute("error", containsString("телефону")));
    }
}
