package ua.supportstats.service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.ActingHead;
import ua.supportstats.domain.AppUser;
import ua.supportstats.repo.ActingHeadRepository;
import ua.supportstats.repo.AppUserRepository;

/**
 * «Виконувач обов'язків керівника відділу технічної підтримки»: керівник призначає менеджера на період своєї відсутності.
 * У цей період менеджер має права керівника відділу (крім керування самим керівником і призначеннями в.о.).
 */
@Service
@Transactional
public class ActingHeadService {
    private static final DateTimeFormatter D = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final long CACHE_MS = 15_000;

    private final ActingHeadRepository repo;
    private final AppUserRepository users;
    private final ZoneId zone;

    private volatile Cached cache = new Cached(null, null, 0);

    private record Cached(LocalDate day, ActingHead head, long at) {
    }

    public ActingHeadService(ActingHeadRepository repo, AppUserRepository users, AppProperties props) {
        this.repo = repo;
        this.users = users;
        this.zone = props.timeZone();
    }

    public LocalDate today() {
        return LocalDate.now(zone);
    }

    /** Хто виконує обов'язки керівника сьогодні (кешується на кілька секунд — перевіряється на кожному запиті). */
    @Transactional(readOnly = true)
    public Optional<ActingHead> current() {
        LocalDate day = today();
        Cached c = cache;
        if (!day.equals(c.day()) || System.currentTimeMillis() - c.at() > CACHE_MS) {
            ActingHead h = repo.activeOn(day).stream().filter(a -> a.getUser().isEnabled()).findFirst().orElse(null);
            c = new Cached(day, h, System.currentTimeMillis());
            cache = c;
        }
        return Optional.ofNullable(c.head());
    }

    /** Чи виконує користувач (за логіном) обов'язки керівника сьогодні. */
    public boolean isActing(String username) {
        return username != null && current().map(a -> a.getUser().getUsername().equalsIgnoreCase(username)).orElse(false);
    }

    @Transactional(readOnly = true)
    public List<ActingHead> list() {
        return repo.findAllByOrderByFromDateDesc();
    }

    /** Менеджери, яких можна призначити (активні, не керівник). */
    @Transactional(readOnly = true)
    public List<AppUser> candidates() {
        return users.findAllByOrderByUsername().stream().filter(u -> u.isEnabled() && u.getRole() == AppUser.Role.USER)
                .sorted(java.util.Comparator.comparing(u -> u.getDisplayName().toLowerCase())).toList();
    }

    public ActingHead create(Long userId, LocalDate from, LocalDate to, String note, AppUser actor) {
        if (userId == null) throw new IllegalArgumentException("Оберіть менеджера, який виконуватиме обов'язки керівника");
        AppUser u = users.findById(userId).orElseThrow(() -> new IllegalArgumentException("Менеджера не знайдено"));
        if (u.getRole() != AppUser.Role.USER) throw new IllegalArgumentException("Виконувачем обов'язків можна призначити лише менеджера технічної підтримки");
        if (!u.isEnabled()) throw new IllegalArgumentException("У «" + u.getDisplayName() + "» вимкнено доступ до системи");
        if (from == null) throw new IllegalArgumentException("Вкажіть, з якої дати менеджер виконує обов'язки");
        if (to == null) throw new IllegalArgumentException("Вкажіть, по яку дату менеджер виконує обов'язки");
        if (to.isBefore(from)) throw new IllegalArgumentException("Дата «по» не може бути раніше дати «з»");
        if (to.isBefore(today())) throw new IllegalArgumentException("Період уже минув — вкажіть сьогоднішню або майбутню дату");
        if (from.plusDays(366).isBefore(to)) throw new IllegalArgumentException("Період задовгий (до року)");
        String n = note == null ? "" : note.strip();
        if (n.length() > 500) throw new IllegalArgumentException("Коментар задовгий (до 500 символів)");
        for (ActingHead o : repo.overlapping(from, to, null)) {
            throw new IllegalArgumentException("Цей період перетинається з уже призначеним: " + o.getUser().getDisplayName()
                    + " (" + D.format(o.getFromDate()) + " – " + D.format(o.getToDate()) + "). Обов'язки керівника виконує одна людина.");
        }
        ActingHead a = repo.save(new ActingHead(u, from, to, n, actor == null ? "" : actor.getDisplayName()));
        reset();
        return a;
    }

    /** Завершити достроково (сьогодні вже без прав). Майбутній або сьогоднішній період просто скасовується. */
    public ActingHead finish(long id) {
        ActingHead a = get(id);
        LocalDate today = today();
        if (!a.getFromDate().isBefore(today)) repo.delete(a);
        else if (!a.getToDate().isBefore(today)) a.endOn(today.minusDays(1));
        reset();
        return a;
    }

    public ActingHead delete(long id) {
        ActingHead a = get(id);
        repo.delete(a);
        reset();
        return a;
    }

    @Transactional(readOnly = true)
    public ActingHead get(long id) {
        return repo.findById(id).orElseThrow(() -> new IllegalArgumentException("Призначення не знайдено"));
    }

    public static String period(ActingHead a) {
        return D.format(a.getFromDate()) + " – " + D.format(a.getToDate());
    }

    private void reset() {
        cache = new Cached(null, null, 0);
    }
}
