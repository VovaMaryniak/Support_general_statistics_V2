package ua.supportstats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.Interaction;
import ua.supportstats.domain.Source;
import ua.supportstats.domain.Workoff;
import ua.supportstats.repo.InteractionRepository;
import ua.supportstats.repo.WorkoffRepository;
import ua.supportstats.service.*;

/** Люди прив'язані за обліковим записом: ПІБ завжди актуальне, тезки не плутаються. */
@AutoConfigureMockMvc
class ManagerNamesTest extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired UserService users;
    @Autowired InteractionService interactions;
    @Autowired InteractionRepository repo;
    @Autowired ManagerNameService names;
    @Autowired WorkoffService workoffs;
    @Autowired WorkoffRepository workoffRepo;
    @Autowired StatsService stats;

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM workoffs");
        jdbc.update("DELETE FROM interactions WHERE external_id LIKE 'demo-old%'");
        jdbc.update("DELETE FROM manager_aliases");
        jdbc.update("DELETE FROM app_users WHERE username IN ('maria', 'okh', 'oksana', 'head2')");
    }

    Interaction call(String id, String manager) {
        return interactions.upsert(Source.BINOTEL, id, Instant.now(), it -> it.setManager(manager)).interaction();
    }

    String shown(String id) {
        return repo.findBySourceAndExternalId(Source.BINOTEL, id).orElseThrow().getManager();
    }

    @Test
    void peopleAreLinkedByAccount() throws Exception {
        var admin = user("admin").roles("ADMIN");
        AppUser maria = users.create("maria", "Марія Пиндик", "password123", AppUser.Role.USER);
        call("c1", "Марія Пиндик");
        Workoff w = workoffs.create(maria.getId(), Workoff.Kind.OWED, LocalDate.now(), 1, 0, "", maria);

        // старий запис, де автор (керівник) збережений лише текстом зі старим ПІБ, — показує поточне ПІБ керівника
        Long legacy = jdbc.queryForObject("INSERT INTO workoffs (user_id, kind, work_date, minutes, comment, created_by) "
                + "VALUES (?, 'OWED', current_date, 30, '', 'Оксана Кожушко') RETURNING id", Long.class, maria.getId());
        names.linkPending();
        assertThat(workoffRepo.findById(legacy).orElseThrow().getCreatedBy())
                .isEqualTo(users.byUsername("admin").getDisplayName() + "(керівник відділу технічної підтримки)");

        // Зміна ПІБ — нове ім'я всюди: у зверненнях і в «вніс(-ла)»
        mvc.perform(post("/users/" + maria.getId()).with(admin).with(csrf()).param("username", "maria")
                .param("fullName", "Марія").param("role", "USER").param("enabled", "true")).andExpect(status().is3xxRedirection());
        assertThat(shown("c1")).isEqualTo("Марія");
        assertThat(workoffRepo.findById(w.getId()).orElseThrow().getCreatedBy()).isEqualTo("Марія");
        call("c1", "Марія Пиндик"); // повторна синхронізація з тим самим іменем джерела — прив'язка лишається
        assertThat(shown("c1")).isEqualTo("Марія");

        // Двоє людей з однаковим ПІБ
        AppUser head = users.create("okh", "Оксана Кожушко", "password123", AppUser.Role.USER);
        AppUser oksana = users.create("oksana", "Оксана Кожушко", "password123", AppUser.Role.USER);
        call("c2", "Оксана Кожушко"); // з джерела: неоднозначно — не прив'язується навмання
        assertThat(repo.findBySourceAndExternalId(Source.BINOTEL, "c2").orElseThrow().getManagerUser()).isNull();
        assertThat(names.unknown()).extracting(ManagerNameService.Unknown::name).containsExactly("Оксана Кожушко");
        mvc.perform(get("/users").with(admin)).andExpect(content().string(containsString("Оксана Кожушко (oksana)")))
                .andExpect(content().string(containsString("Оксана Кожушко (okh)")));

        // Керівник вказує, чиє це ім'я — і нові звернення з ним теж її
        mvc.perform(post("/users/names/bind").with(admin).with(csrf()).param("name", "Оксана Кожушко").param("userId", "" + oksana.getId()))
                .andExpect(flash().attribute("success", containsString("оновлено звернень 1")));
        call("c3", "Оксана Кожушко");
        assertThat(repo.findBySourceAndExternalId(Source.BINOTEL, "c3").orElseThrow().getManagerUser().getId()).isEqualTo(oksana.getId());
        assertThat(names.unknown()).isEmpty();

        // Перейменування однієї з тезок не зачіпає іншу
        users.update(oksana.getId(), null, "Оксана", AppUser.Role.USER, true, "admin");
        assertThat(shown("c2")).isEqualTo("Оксана");
        assertThat(users.byId(head.getId()).getDisplayName()).isEqualTo("Оксана Кожушко");

        // Статистика і фільтр — за обліковим записом
        Filters f = Filters.of(Map.of(), java.time.ZoneId.of("Europe/Kyiv"));
        var byManager = stats.compute(f).byManager();
        assertThat(byManager).extracting(StatsService.Row::label).contains("Оксана", "Марія");
        var row = byManager.stream().filter(r -> r.label().equals("Оксана")).findFirst().orElseThrow();
        assertThat(row.sub()).isEqualTo("user:" + oksana.getId());
        assertThat(row.n()).isEqualTo(2);
        mvc.perform(get("/interactions").param("manager", "user:" + oksana.getId()).with(admin)).andExpect(status().isOk())
                .andExpect(content().string(containsString("<span class=\"call-manager\" data-f=\"manager\">Оксана</span>")))
                .andExpect(content().string(not(containsString("<span class=\"call-manager\" data-f=\"manager\">Марія</span>"))));
        mvc.perform(get("/").param("manager", "user:" + oksana.getId()).with(admin)).andExpect(status().isOk());

        // Видалення користувача: у зверненнях лишається його ім'я
        users.delete(maria.getId(), "admin");
        Interaction c1 = repo.findBySourceAndExternalId(Source.BINOTEL, "c1").orElseThrow();
        assertThat(c1.getManagerUser()).isNull();
        assertThat(c1.getManager()).isEqualTo("Марія");
    }

    @Test
    void interactionsAreNotAutoLinkedToHeadOfDepartment() throws Exception {
        users.create("head2", "Оксана Кожушко", "password123", AppUser.Role.USER);
        jdbc.update("UPDATE app_users SET role = 'ADMIN' WHERE username = 'head2'"); // керівник лише один — у тесті ставимо напряму
        AppUser head = users.byUsername("head2");
        AppUser oksana = users.create("oksana", "Оксана", "password123", AppUser.Role.USER);
        call("h1", "Оксана Кожушко"); // ім'я збігається лише з керівником — не прив'язуємо до нього
        assertThat(repo.findBySourceAndExternalId(Source.BINOTEL, "h1").orElseThrow().getManagerUser()).isNull();
        assertThat(names.unknownCount()).isEqualTo(1);
        mvc.perform(get("/").with(user("admin").roles("ADMIN"))).andExpect(content().string(containsString("/users#names")));

        names.bind("Оксана Кожушко", oksana.getId());
        users.update(oksana.getId(), null, "Оксана К.", AppUser.Role.USER, true, "admin");
        assertThat(shown("h1")).isEqualTo("Оксана К.");
        assertThat(users.byId(head.getId()).getDisplayName()).isEqualTo("Оксана Кожушко");
        Workoff w = workoffs.create(oksana.getId(), Workoff.Kind.OWED, LocalDate.now(), 0, 30, "", head);
        assertThat(workoffRepo.findById(w.getId()).orElseThrow().getCreatedBy())
                .isEqualTo("Оксана Кожушко(керівник відділу технічної підтримки)");
        Long old = jdbc.queryForObject("INSERT INTO workoffs (user_id, kind, work_date, minutes, comment, created_by) "
                + "VALUES (?, 'OWED', current_date, 30, '', 'Оксана') RETURNING id", Long.class, oksana.getId());
        assertThat(workoffRepo.findById(old).orElseThrow().getCreatedBy()).isEqualTo("Оксана(керівник відділу технічної підтримки)");

        // якщо менеджер має таке ПІБ — звернення його, навіть коли так само звуть керівника
        users.update(oksana.getId(), null, "Оксана Кожушко", AppUser.Role.USER, true, "admin");
        jdbc.update("DELETE FROM manager_aliases");
        call("h2", "Оксана Кожушко");
        assertThat(repo.findBySourceAndExternalId(Source.BINOTEL, "h2").orElseThrow().getManagerUser().getId()).isEqualTo(oksana.getId());
    }

    @Test
    void sameNamesAreAllowedAndOldDemoDataIsLinked(@Autowired People people) {
        AppUser a = users.create("oksana", "Оксана К.", "password123", AppUser.Role.USER);
        AppUser b = users.create("okh", "Оксана К.", "password123", AppUser.Role.USER);
        assertThat(people.find("Оксана К. (okh)").getId()).isEqualTo(b.getId());
        assertThat(people.find("Оксана К.").getId()).isEqualTo(a.getId()); // однакове ПІБ — без помилки
        assertThat(people.label(a)).isEqualTo("Оксана К. (oksana)");

        // старі демозвернення з ім'ям, яке нікому не належить, розподіляються між менеджерами
        interactions.upsert(Source.BINOTEL, "demo-old-1", Instant.now(), it -> it.setManager("Оксана Кожушко"));
        names.linkPending();
        assertThat(repo.findBySourceAndExternalId(Source.BINOTEL, "demo-old-1").orElseThrow().getManagerUser()).isNotNull();
    }
}
