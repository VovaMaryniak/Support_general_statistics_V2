package ua.supportstats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.BaRequest;
import ua.supportstats.domain.Source;
import ua.supportstats.repo.*;
import ua.supportstats.service.ExcelSheets;
import ua.supportstats.service.ExcelSheets.Col;
import ua.supportstats.service.ExcelSheets.SheetData;
import ua.supportstats.service.InteractionService;
import ua.supportstats.service.UserService;

@AutoConfigureMockMvc
class ExcelBlocksTest extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired UserService users;
    @Autowired AppUserRepository userRepo;
    @Autowired CategoryRepository categories;
    @Autowired AbsenceRepository absences;
    @Autowired WorkoffRepository workoffs;
    @Autowired BaRequestRepository requests;
    @Autowired DirectionMemberRepository members;
    @Autowired InteractionRepository interactions;
    @Autowired InteractionService interactionService;

    final RequestPostProcessor admin = user("admin").roles("ADMIN");
    final RequestPostProcessor maria = user("maria").roles("USER");

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM workoffs");
        jdbc.update("DELETE FROM absences");
        jdbc.update("DELETE FROM direction_members");
        jdbc.update("DELETE FROM app_users WHERE username IN ('maria', 'oksana', 'ivan')");
    }

    static MockMultipartFile xlsx(String sheet, List<String> head, Object[]... rows) throws Exception {
        List<Col> cols = head.stream().map(h -> new Col(h, 10)).toList();
        return new MockMultipartFile("file", "data.xlsx", "application/octet-stream",
                ExcelSheets.write(new SheetData(sheet, cols, new ArrayList<>(Arrays.asList(rows)))));
    }

    ResultActions upload(String url, MockMultipartFile f, RequestPostProcessor who) throws Exception {
        return mvc.perform(multipart(url).file(f).with(who).with(csrf()));
    }

    /** Файл експорту, завантажений назад без змін, нічого не додає. */
    void roundTrip(String exportUrl, String importUrl) throws Exception {
        byte[] body = mvc.perform(get(exportUrl).with(admin)).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString(".xlsx")))
                .andReturn().getResponse().getContentAsByteArray();
        try (var wb = WorkbookFactory.create(new ByteArrayInputStream(body))) {
            assertThat(wb.getSheetAt(0).getLastRowNum()).isPositive();
        }
        upload(importUrl, new MockMultipartFile("file", "export.xlsx", "application/octet-stream", body), admin)
                .andExpect(flash().attribute("success", containsString("додано 0")));
    }

    @Test
    void categoriesUsersAndDirections() throws Exception {
        AppUser m = users.create("maria", "Марія Пиндик", "password123", AppUser.Role.USER);
        users.create("oksana", "Оксана Кожушко", "password123", AppUser.Role.USER);
        mvc.perform(post_categories("Оплата"));

        // Категорії: нова + зміна стану наявної + помилка
        upload("/categories/import", xlsx("К", List.of("Назва", "Стан"),
                        new Object[]{"оплата", "Вимкнена"}, new Object[]{"Доставка", null}, new Object[]{null, "Активна"}), admin)
                .andExpect(flash().attribute("success", containsString("додано 1, оновлено 1, пропущено 1")))
                .andExpect(flash().attribute("importErrors", List.of("Рядок 4: порожня назва")));
        assertThat(categories.findByNameIgnoreCase("Оплата").orElseThrow().isActive()).isFalse();
        roundTrip("/categories/export.xlsx", "/categories/import");
        upload("/categories/import", xlsx("К", List.of("Назва"), new Object[]{"X"}), maria).andExpect(status().isForbidden());

        // Користувачі: новий, без пароля, оновлення ролі наявного
        upload("/users/import", xlsx("К", List.of("Логін", "ПІБ", "Роль", "Доступ", "Новий пароль"),
                        new Object[]{"ivan", "Іван Мельник", "Менеджер технічної підтримки", "Активний", "secret1234"},
                        new Object[]{"petro", "Петро", null, null, null},
                        new Object[]{"oksana", "Оксана Кожушко", "Керівник відділу технічної підтримки", null, null}), admin)
                .andExpect(flash().attribute("success", containsString("додано 1, пропущено 2")));
        assertThat(userRepo.findByUsernameIgnoreCase("ivan").orElseThrow().getFullName()).isEqualTo("Іван Мельник");
        // керівник відділу лише один: роль «Керівник» з файлу не призначається
        assertThat(userRepo.findByUsernameIgnoreCase("oksana").orElseThrow().getRole()).isEqualTo(AppUser.Role.USER);
        assertThat(userRepo.findByUsernameIgnoreCase("petro")).isEmpty();
        roundTrip("/users/export.xlsx", "/users/import");
        mvc.perform(get("/users/export.xlsx").with(maria)).andExpect(status().isForbidden());

        // Напрямки
        upload("/directions/import", xlsx("Н", List.of("Напрямок", "Порядок", "Менеджер"),
                        new Object[]{"Jira Service Management", 2, "Іван Мельник"}, new Object[]{"Jira", 1, "maria"},
                        new Object[]{"Outlook", 1, "Марія Пиндик"}, new Object[]{"Пошта2", 1, "maria"}), admin)
                .andExpect(flash().attribute("success", containsString("додано 3, пропущено 1")));
        var jira = members.findBySourceOrderByPositionAscIdAsc(Source.JIRA);
        assertThat(jira.getFirst().getUser().getId()).isEqualTo(m.getId());
        roundTrip("/directions/export.xlsx", "/directions/import");

        mvc.perform(get("/sync/export.xlsx").with(admin)).andExpect(status().isOk());
        mvc.perform(get("/sync/export.xlsx").with(maria)).andExpect(status().isForbidden());
    }

    private org.springframework.test.web.servlet.RequestBuilder post_categories(String name) {
        return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/categories")
                .param("name", name).with(admin).with(csrf());
    }

    @Test
    void absencesWorkoffsAndRequests() throws Exception {
        AppUser m = users.create("maria", "Марія Пиндик", "password123", AppUser.Role.USER);
        users.create("oksana", "Оксана Кожушко", "password123", AppUser.Role.USER);
        LocalDate d = LocalDate.of(2026, 12, 7);

        // Відсутність: цілі дні, період з часом, помилка
        upload("/absences/import", xlsx("В", List.of("Менеджер", "Статус", "З", "По", "Коментар"),
                        new Object[]{"Марія Пиндик", "Відпустка", d, d.plusDays(4), "щорічна"},
                        new Object[]{"oksana", "Був відсутній в зазначений час", "07.12.2026 10:00", "07.12.2026 12:30", null},
                        new Object[]{"Хтось", "Вихідний", d, null, null}), admin)
                .andExpect(flash().attribute("success", containsString("додано 2, пропущено 1")))
                .andExpect(flash().attribute("importErrors", List.of("Рядок 4: користувача «Хтось» не знайдено")));
        roundTrip("/absences/export.xlsx?month=2026-12", "/absences/import");
        assertThat(absences.count()).isEqualTo(2);

        // Відпрацювання: менеджер експортує, але не імпортує
        upload("/workoffs/import", xlsx("В", List.of("Дата", "Менеджер", "Запис", "Години", "Хвилини", "Коментар"),
                        new Object[]{d, "Марія Пиндик", "Години до відпрацювання", 8, 0, "лікарняний"},
                        new Object[]{d.plusDays(5), "maria", "Відпрацювання", 2, 30, null},
                        new Object[]{d, "maria", "Відпрацювання", 0, 0, null}), admin)
                .andExpect(flash().attribute("success", containsString("додано 2, пропущено 1")));
        roundTrip("/workoffs/export.xlsx", "/workoffs/import");
        assertThat(workoffs.count()).isEqualTo(2);
        mvc.perform(get("/workoffs/export.xlsx").with(maria)).andExpect(status().isForbidden());
        upload("/workoffs/import", xlsx("В", List.of("Дата", "Менеджер", "Запис"), new Object[]{d, "maria", "Відпрацювання"}), maria)
                .andExpect(status().isForbidden());

        // Запити до БА: менеджер не імпортує; керівник імпортує на вказаного менеджера
        upload("/requests/import", xlsx("Запити", List.of("Запит"), new Object[]{"Х"}), maria).andExpect(status().isForbidden());
        mvc.perform(get("/requests/export.xlsx").with(maria)).andExpect(status().isForbidden());
        upload("/requests/import", xlsx("Запити", List.of("Дата", "Заклад", "Від кого", "Запит", "Менеджер", "Статус"),
                        new Object[]{"01.12.2026 09:15", "Кафе «Ранок»", "Ігор", "Додати знижки", "Марія Пиндик", null},
                        new Object[]{null, "Піцерія", "Олег", null, null, null}), admin)
                .andExpect(flash().attribute("success", containsString("додано 1, пропущено 1")));
        BaRequest r = requests.findAll().getFirst();
        assertThat(r.getManager().getId()).isEqualTo(m.getId());
        assertThat(r.getCreatedAt()).isEqualTo(Instant.parse("2026-12-01T07:15:00Z"));
        // Керівник оновлює статус через той самий файл
        upload("/requests/import", xlsx("Запити", List.of("Заклад", "Від кого", "Запит", "Менеджер", "Статус", "Коментар до рішення"),
                        new Object[]{"Кафе «Ранок»", "Ігор", "Додати знижки", "Марія Пиндик", "Прийнято", "У планах на січень"}), admin)
                .andExpect(flash().attribute("success", containsString("додано 0, оновлено 1")));
        r = requests.findById(r.getId()).orElseThrow();
        assertThat(r.getStatus()).isEqualTo(BaRequest.Status.ACCEPTED);
        assertThat(r.getDecisionComment()).isEqualTo("У планах на січень");
        roundTrip("/requests/export.xlsx", "/requests/import");
        assertThat(requests.count()).isEqualTo(1);

        // Не Excel і порожній файл
        upload("/workoffs/import", new MockMultipartFile("file", "a.txt", "text/plain", "x".getBytes()), admin)
                .andExpect(flash().attribute("error", containsString("Оберіть файл Excel")));
        upload("/workoffs/import", xlsx("В", List.of("Щось"), new Object[]{"x"}), admin)
                .andExpect(flash().attribute("error", containsString("не знайдено рядка заголовків")));
    }

    @Test
    void interactionsExportCanBeImportedBack() throws Exception {
        interactionService.upsert(Source.JIRA, "SUP-7", Instant.parse("2026-12-03T08:00:00Z"), it -> {
            it.setChannel("Портал");
            it.setQuestion("Не друкує чек");
        }, null, false);
        byte[] export = mvc.perform(get("/export.xlsx").param("from", "2026-12-01").param("to", "2026-12-05").with(admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        // Змінюємо менеджера в «Звернення» і завантажуємо назад
        byte[] edited;
        try (var wb = WorkbookFactory.create(new ByteArrayInputStream(export)); var out = new java.io.ByteArrayOutputStream()) {
            var sh = wb.getSheet("Звернення");
            var head = sh.getRow(0);
            int mgr = -1, cat = -1;
            for (var c : head) {
                if (c.getStringCellValue().equals("Менеджер")) mgr = c.getColumnIndex();
                if (c.getStringCellValue().equals("Категорія")) cat = c.getColumnIndex();
            }
            sh.getRow(1).createCell(mgr).setCellValue("Олена Коваль");
            sh.getRow(1).createCell(cat).setCellValue("Друк чеків");
            wb.write(out);
            edited = out.toByteArray();
        }
        mvc.perform(multipart("/import").file(new MockMultipartFile("file", "e.xlsx", "application/octet-stream", edited))
                .with(admin).with(csrf())).andExpect(status().isOk());
        assertThat(interactions.count()).isEqualTo(1);
        var it = interactions.findBySourceAndExternalId(Source.JIRA, "SUP-7").orElseThrow();
        assertThat(it.getManager()).isEqualTo("Олена Коваль");
        assertThat(jdbc.queryForObject("SELECT c.name FROM interactions i JOIN categories c ON c.id = i.category_id", String.class))
                .isEqualTo("Друк чеків");
        assertThat(it.getChannel()).isEqualTo("Портал");
    }
}
