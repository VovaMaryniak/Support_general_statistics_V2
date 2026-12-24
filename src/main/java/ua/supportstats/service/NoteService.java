package ua.supportstats.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.Note;
import ua.supportstats.repo.NoteRepository;

/** Закладки та нагадування: особисті записи кожного користувача. */
@Service
public class NoteService {
    public record Form(String title, String body, String url, Note.Color color, boolean pinned, LocalDateTime remindAt,
                       Note.Repeat repeat) {
    }

    /** Підсумки для вкладок. */
    public record Counts(long all, long reminders, long bookmarks, long due, long today, long done) {
    }

    private final NoteRepository repo;
    private final ZoneId zone;

    public NoteService(NoteRepository repo, AppProperties props) {
        this.repo = repo;
        this.zone = props.timeZone();
    }

    public ZoneId zone() { return zone; }

    /** Вкладки: all — усі активні, reminders, bookmarks (без нагадування), done — виконані. */
    @Transactional(readOnly = true)
    public List<Note> list(AppUser owner, String tab, String q) {
        String needle = q == null ? "" : q.strip().toLowerCase(Locale.ROOT);
        Comparator<Note> order = Comparator.comparing((Note n) -> !n.isDue())
                .thenComparing(n -> !n.isPinned())
                .thenComparing(n -> n.getRemindAt() == null ? Instant.MAX : n.getRemindAt())
                .thenComparing(Note::getUpdatedAt, Comparator.reverseOrder());
        return repo.findByOwnerId(owner.getId()).stream()
                .filter(n -> switch (tab) {
                    case "done" -> n.isDone();
                    case "reminders" -> !n.isDone() && n.isReminder();
                    case "bookmarks" -> !n.isDone() && !n.isReminder();
                    default -> !n.isDone();
                })
                .filter(n -> needle.isEmpty() || (n.getTitle() + " " + n.getBody() + " " + n.getUrl()).toLowerCase(Locale.ROOT).contains(needle))
                .sorted("done".equals(tab) ? Comparator.comparing(Note::getDoneAt, Comparator.nullsLast(Comparator.reverseOrder())) : order)
                .toList();
    }

    @Transactional(readOnly = true)
    public Counts counts(AppUser owner) {
        List<Note> all = repo.findByOwnerId(owner.getId());
        List<Note> active = all.stream().filter(n -> !n.isDone()).toList();
        return new Counts(active.size(), active.stream().filter(Note::isReminder).count(),
                active.stream().filter(n -> !n.isReminder()).count(), active.stream().filter(Note::isDue).count(),
                active.stream().filter(n -> n.isToday(zone)).count(), all.size() - active.size());
    }

    public long dueCount(AppUser owner) {
        return owner == null ? 0 : repo.countDue(owner.getId(), Instant.now());
    }

    @Transactional(readOnly = true)
    public Note get(long id, AppUser owner) {
        return repo.findByIdAndOwnerId(id, owner.getId()).orElseThrow(() -> new IllegalArgumentException("Запис не знайдено"));
    }

    @Transactional
    public Note save(Long id, Form f, AppUser owner) {
        Note n = id == null ? new Note(owner) : get(id, owner);
        String title = clean(f.title());
        String body = f.body() == null ? "" : f.body().strip();
        if (title.isEmpty() && !body.isEmpty()) title = clean(body.lines().findFirst().orElse(""));
        if (title.isEmpty()) throw new IllegalArgumentException("Вкажіть назву або текст запису");
        if (title.length() > 200) title = title.substring(0, 199) + "…";
        if (body.length() > 4000) throw new IllegalArgumentException("Текст задовгий (до 4000 символів)");
        String url = f.url() == null || f.url().isBlank() ? "" : link(f.url());
        Instant at = null;
        if (f.remindAt() != null) {
            at = f.remindAt().atZone(zone).toInstant();
            boolean timeChanged = n.getRemindAt() == null || !n.getRemindAt().equals(at);
            if (timeChanged && at.isBefore(Instant.now().minusSeconds(60)))
                throw new IllegalArgumentException("Час нагадування вже минув — вкажіть майбутній час");
            if (f.remindAt().toLocalDate().isAfter(LocalDate.now(zone).plusYears(5)))
                throw new IllegalArgumentException("Невірна дата нагадування");
        }
        n.update(title, body, url, f.color() == null ? Note.Color.DEFAULT : f.color(), f.pinned(), at,
                f.repeat() == null ? Note.Repeat.NONE : f.repeat());
        return repo.save(n);
    }

    @Transactional
    public Note complete(long id, AppUser owner) {
        Note n = get(id, owner);
        n.complete(zone);
        return n;
    }

    @Transactional
    public Note reopen(long id, AppUser owner) {
        Note n = get(id, owner);
        n.reopen();
        return n;
    }

    /** Відкласти: «15», «60» хвилин або «tomorrow» — завтра о 9:00. */
    @Transactional
    public Note snooze(long id, String how, AppUser owner) {
        Note n = get(id, owner);
        Instant until = switch (how) {
            case "tomorrow" -> LocalDate.now(zone).plusDays(1).atTime(9, 0).atZone(zone).toInstant();
            case "60" -> Instant.now().plusSeconds(3600);
            case "180" -> Instant.now().plusSeconds(3 * 3600);
            default -> Instant.now().plusSeconds(15 * 60);
        };
        n.snooze(until);
        return n;
    }

    @Transactional
    public Note pin(long id, AppUser owner) {
        Note n = get(id, owner);
        n.togglePin();
        return n;
    }

    @Transactional
    public Note delete(long id, AppUser owner) {
        Note n = get(id, owner);
        repo.delete(n);
        return n;
    }

    /** Нагадування, про які треба показати сповіщення; одразу позначаються показаними. */
    @Transactional
    public List<Note> takeToNotify(AppUser owner) {
        List<Note> list = repo.findToNotify(owner.getId(), Instant.now());
        list.forEach(Note::markNotified);
        return list;
    }

    /** Посилання: лише http(s). «site.ua/...» доповнюється https://. */
    static String link(String text) {
        String u = text.strip();
        if (!u.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) u = "https://" + u;
        try {
            java.net.URI uri = java.net.URI.create(u);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!scheme.equals("http") && !scheme.equals("https") || uri.getHost() == null || !uri.getHost().contains("."))
                throw new IllegalArgumentException();
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Невірне посилання: «" + text.strip() + "». Вставте адресу, що починається з https://");
        }
        if (u.length() > 2000) throw new IllegalArgumentException("Посилання задовге");
        return u;
    }

    private static String clean(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").strip();
    }
}
