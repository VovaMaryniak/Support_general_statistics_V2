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
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.Note;
import ua.supportstats.repo.NoteRepository;
import ua.supportstats.service.UserService;

/** «Закладки та нагадування»: особисті записи, сповіщення, повтор, відкладання. */
@AutoConfigureMockMvc
class NoteTest extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired UserService users;
    @Autowired NoteRepository notes;

    private static final ZoneId KYIV = ZoneId.of("Europe/Kyiv");
    private static final DateTimeFormatter LOCAL = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM notes");
        jdbc.update("DELETE FROM app_users WHERE username IN ('note_m1', 'note_m2')");
    }

    @Test
    void personalNotesAndReminders() throws Exception {
        users.create("note_m1", "Катерина Нотатка", "password123", AppUser.Role.USER);
        users.create("note_m2", "Олеся Інша", "password123", AppUser.Role.USER);
        var m1 = user("note_m1").roles("USER");
        var m2 = user("note_m2").roles("USER");

        // Закладка з посиланням
        mvc.perform(post("/notes").with(m1).with(csrf()).param("title", "Інструкція ЕСОЗ").param("url", "esoz.gov.ua/docs")
                .param("color", "BLUE")).andExpect(flash().attribute("success", "Закладку збережено"));
        Note bm = notes.findAll().getFirst();
        assertThat(bm.getUrl()).isEqualTo("https://esoz.gov.ua/docs");
        assertThat(bm.isReminder()).isFalse();
        mvc.perform(post("/notes").with(m1).with(csrf()).param("title", "x").param("url", "javascript:alert(1)"))
                .andExpect(flash().attribute("error", containsString("Невірне посилання")));
        mvc.perform(post("/notes").with(m1).with(csrf()).param("title", " ")).andExpect(flash().attribute("error", containsString("назву")));

        // Нагадування: у минулому не можна, у майбутньому — так
        String past = LocalDateTime.now(KYIV).minusHours(2).format(LOCAL);
        mvc.perform(post("/notes").with(m1).with(csrf()).param("title", "Передзвонити").param("remind", "true").param("remindAt", past))
                .andExpect(flash().attribute("error", containsString("минув")));
        String later = LocalDateTime.now(KYIV).plusHours(1).format(LOCAL);
        mvc.perform(post("/notes").with(m1).with(csrf()).param("title", "Передзвонити КНП «ЦПМСД №3»").param("body", "067 111 22 33")
                .param("remind", "true").param("remindAt", later).param("repeat", "DAILY"))
                .andExpect(flash().attribute("success", containsString("Нагадування створено")));
        Note r = notes.findAll().stream().filter(Note::isReminder).findFirst().orElseThrow();
        assertThat(r.getRepeat()).isEqualTo(Note.Repeat.DAILY);

        // Чужі записи не видно і змінити не можна
        mvc.perform(get("/notes").with(m1)).andExpect(content().string(containsString("Передзвонити КНП «ЦПМСД №3»")));
        mvc.perform(get("/notes").with(m2)).andExpect(content().string(not(containsString("Передзвонити КНП"))));
        mvc.perform(post("/notes/" + r.getId() + "/delete").with(m2).with(csrf())).andExpect(flash().attribute("error", "Запис не знайдено"));
        mvc.perform(get("/notes").with(m2).param("edit", String.valueOf(r.getId()))).andExpect(content().string(containsString("Запис не знайдено")));

        // Час ще не настав — сповіщень немає
        mvc.perform(get("/notes/due").with(m1)).andExpect(jsonPath("$.due").value(0)).andExpect(jsonPath("$.items.length()").value(0));

        // Час настав: сповіщення приходить один раз, лічильник у меню горить
        jdbc.update("UPDATE notes SET remind_at = now() - interval '1 minute', notified_at = NULL WHERE id = ?", r.getId());
        mvc.perform(get("/notes/due").with(m1)).andExpect(jsonPath("$.due").value(1))
                .andExpect(jsonPath("$.items[0].title").value("Передзвонити КНП «ЦПМСД №3»"));
        mvc.perform(get("/notes/due").with(m1)).andExpect(jsonPath("$.items.length()").value(0)).andExpect(jsonPath("$.due").value(1));
        mvc.perform(get("/notes/due").with(m2)).andExpect(jsonPath("$.due").value(0));
        mvc.perform(get("/notes").with(m1)).andExpect(content().string(containsString("data-notes-badge")))
                .andExpect(content().string(containsString("Час настав ·")));

        // Відкласти на 15 хв (зі спливаючого вікна)
        mvc.perform(post("/notes/" + r.getId() + "/quick").with(m1).with(csrf()).param("action", "snooze").param("how", "15"))
                .andExpect(jsonPath("$.ok").value(true)).andExpect(jsonPath("$.due").value(0));
        Note snoozed = notes.findById(r.getId()).orElseThrow();
        assertThat(snoozed.getRemindAt()).isBetween(Instant.now().plusSeconds(14 * 60), Instant.now().plusSeconds(16 * 60));

        // Повторюване «Виконано» — переноситься на наступний день о тій самій годині, не закривається
        jdbc.update("UPDATE notes SET remind_at = now() - interval '5 minute' WHERE id = ?", r.getId());
        Instant before = notes.findById(r.getId()).orElseThrow().getRemindAt();
        mvc.perform(post("/notes/" + r.getId() + "/done").with(m1).with(csrf())).andExpect(flash().attribute("success", containsString("Наступне нагадування")));
        Note next = notes.findById(r.getId()).orElseThrow();
        assertThat(next.isDone()).isFalse();
        assertThat(next.getRemindAt()).isEqualTo(before.atZone(KYIV).plusDays(1).toInstant());

        // Разова закладка — в архів і назад
        mvc.perform(post("/notes/" + bm.getId() + "/done").with(m1).with(csrf()));
        assertThat(notes.findById(bm.getId()).orElseThrow().isDone()).isTrue();
        mvc.perform(get("/notes").with(m1).param("tab", "done")).andExpect(content().string(containsString("Інструкція ЕСОЗ")));
        mvc.perform(post("/notes/" + bm.getId() + "/reopen").with(m1).with(csrf()));
        assertThat(notes.findById(bm.getId()).orElseThrow().isDone()).isFalse();

        mvc.perform(post("/notes/" + bm.getId() + "/delete").with(m1).with(csrf())).andExpect(flash().attribute("success", containsString("Видалено")));
        assertThat(notes.count()).isEqualTo(1);
    }

    @Test
    void weekdaysRepeatSkipsWeekend() {
        // П'ятниця 10:00 → понеділок 10:00
        Instant fri = LocalDateTime.of(2026, 12, 18, 10, 0).atZone(KYIV).toInstant();
        Instant next = Note.Repeat.WEEKDAYS.next(fri, fri, KYIV);
        assertThat(next).isEqualTo(LocalDateTime.of(2026, 12, 21, 10, 0).atZone(KYIV).toInstant());
        // Місячне 31-го → кінець наступного місяця
        Instant jan31 = LocalDateTime.of(2027, 1, 31, 9, 0).atZone(KYIV).toInstant();
        assertThat(Note.Repeat.MONTHLY.next(jan31, jan31, KYIV)).isEqualTo(LocalDateTime.of(2027, 2, 28, 9, 0).atZone(KYIV).toInstant());
    }
}
