package ua.supportstats.service;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.Absence;
import ua.supportstats.domain.AppUser;
import ua.supportstats.repo.AbsenceRepository;
import ua.supportstats.repo.AppUserRepository;

/** Облік відсутності менеджерів технічної підтримки (веде керівник відділу). */
@Service
public class AbsenceService {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter DATE_SHORT = DateTimeFormatter.ofPattern("dd.MM");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final long MAX_DAYS = 366;

    /** Рядок списку: запис + підпис періоду + чи він зараз/попереду/минув. */
    public record Row(Absence absence, String period, String when) {
    }

    /** Стан менеджера зараз: absence == null — працює; next — найближча запланована відсутність. */
    public record Status(AppUser user, Absence absence, String until, Absence next, String nextPeriod) {
    }

    private final AbsenceRepository repo;
    private final AppUserRepository users;
    private final ZoneId zone;

    public AbsenceService(AbsenceRepository repo, AppUserRepository users, AppProperties props) {
        this.repo = repo;
        this.users = users;
        this.zone = props.timeZone();
    }

    public ZoneId zone() {
        return zone;
    }

    /** Менеджери технічної підтримки (активні, роль USER). */
    public List<AppUser> managers() {
        return users.findAllByOrderByUsername().stream()
                .filter(u -> u.isEnabled() && u.getRole() == AppUser.Role.USER)
                .sorted(Comparator.comparing(AppUser::getDisplayName, java.text.Collator.getInstance(Locale.of("uk", "UA"))))
                .toList();
    }

    /**
     * Додає відсутність. Для «Вихідний» і «Відпустка» задаються дати (включно),
     * для «Був відсутній в зазначений час» — початок і кінець з точністю до хвилини.
     */
    @Transactional
    public Absence create(long userId, Absence.Type type, LocalDate fromDate, LocalDate toDate,
                          LocalDateTime fromTime, LocalDateTime toTime, String comment, AppUser author) {
        AppUser u = users.findById(userId).orElseThrow(() -> new IllegalArgumentException("Менеджера не знайдено"));
        if (type == null) throw new IllegalArgumentException("Оберіть статус");
        Instant start;
        Instant end;
        if (type.isWholeDays()) {
            if (fromDate == null) throw new IllegalArgumentException("Вкажіть дату");
            LocalDate last = toDate == null ? fromDate : toDate;
            if (last.isBefore(fromDate)) throw new IllegalArgumentException("Дата «по» раніше за дату «з»");
            if (ChronoUnit.DAYS.between(fromDate, last) >= MAX_DAYS) throw new IllegalArgumentException("Період задовгий (до року)");
            start = fromDate.atStartOfDay(zone).toInstant();
            end = last.plusDays(1).atStartOfDay(zone).toInstant();
        } else {
            if (fromTime == null || toTime == null) throw new IllegalArgumentException("Вкажіть, з якого і до якого часу менеджера не було");
            if (!toTime.isAfter(fromTime)) throw new IllegalArgumentException("Кінець періоду має бути пізніше за початок");
            if (ChronoUnit.DAYS.between(fromTime, toTime) >= MAX_DAYS) throw new IllegalArgumentException("Період задовгий (до року)");
            start = fromTime.atZone(zone).toInstant();
            end = toTime.atZone(zone).toInstant();
        }
        String c = comment == null ? "" : comment.strip();
        if (c.length() > 500) throw new IllegalArgumentException("Коментар задовгий (до 500 символів)");
        return repo.save(new Absence(u, type, start, end, c, author));
    }

    @Transactional
    public Absence delete(long id) {
        Absence a = repo.findById(id).orElseThrow(() -> new IllegalArgumentException("Запис не знайдено"));
        repo.delete(a);
        return a;
    }

    @Transactional(readOnly = true)
    public List<Row> list(Long userId, YearMonth month) {
        Instant from = month.atDay(1).atStartOfDay(zone).toInstant();
        Instant to = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant();
        List<Absence> items = userId == null ? repo.overlapping(from, to) : repo.overlappingForUser(userId, from, to);
        Instant now = Instant.now();
        return items.stream().map(a -> new Row(a, period(a),
                a.covers(now) ? "now" : (a.getStartAt().isAfter(now) ? "future" : "past"))).toList();
    }

    /** Поточний стан кожного менеджера. */
    @Transactional(readOnly = true)
    public List<Status> statuses() {
        Instant now = Instant.now();
        List<Absence> soon = repo.overlapping(now, now.plus(Duration.ofDays(60)));
        List<Status> result = new ArrayList<>();
        for (AppUser u : managers()) {
            Absence current = null;
            Absence next = null;
            for (Absence a : soon) {
                if (!a.getUser().getId().equals(u.getId())) continue;
                if (a.covers(now)) {
                    if (current == null || a.getEndAt().isAfter(current.getEndAt())) current = a;
                } else if (a.getStartAt().isAfter(now) && (next == null || a.getStartAt().isBefore(next.getStartAt()))) {
                    next = a;
                }
            }
            result.add(new Status(u, current, current == null ? null : until(current), next, next == null ? null : period(next)));
        }
        return result;
    }

    /** Поточна відсутність користувача (для бейджа на інших сторінках). */
    @Transactional(readOnly = true)
    public Map<Long, Absence> currentByUser() {
        Instant now = Instant.now();
        Map<Long, Absence> m = new HashMap<>();
        for (Absence a : repo.overlapping(now, now.plusSeconds(1))) m.putIfAbsent(a.getUser().getId(), a);
        return m;
    }

    public String period(Absence a) {
        ZonedDateTime s = a.getStartAt().atZone(zone);
        ZonedDateTime e = a.getEndAt().atZone(zone);
        if (a.getType().isWholeDays()) {
            LocalDate first = s.toLocalDate();
            LocalDate last = e.minusNanos(1).toLocalDate();
            long days = ChronoUnit.DAYS.between(first, last) + 1;
            if (days == 1) return DATE.format(first);
            String f = first.getYear() == last.getYear() ? DATE_SHORT.format(first) : DATE.format(first);
            return f + " – " + DATE.format(last) + " (" + days + " " + daysWord(days) + ")";
        }
        if (s.toLocalDate().equals(e.toLocalDate())) {
            return DATE.format(s) + ", " + TIME.format(s) + "–" + TIME.format(e) + " (" + hm(Duration.between(s, e)) + ")";
        }
        return DATE.format(s) + " " + TIME.format(s) + " – " + DATE.format(e) + " " + TIME.format(e);
    }

    private String until(Absence a) {
        ZonedDateTime e = a.getEndAt().atZone(zone);
        if (a.getType().isWholeDays()) {
            LocalDate last = e.minusNanos(1).toLocalDate();
            return last.equals(LocalDate.now(zone)) ? "сьогодні" : "по " + DATE.format(last);
        }
        return e.toLocalDate().equals(LocalDate.now(zone)) ? "до " + TIME.format(e) : "до " + DATE.format(e) + " " + TIME.format(e);
    }

    static String hm(Duration d) {
        long h = d.toHours();
        long m = d.toMinutesPart();
        return h == 0 ? m + " хв" : (m == 0 ? h + " год" : h + " год " + m + " хв");
    }

    static String daysWord(long n) {
        long n10 = n % 10, n100 = n % 100;
        if (n10 == 1 && n100 != 11) return "день";
        if (n10 >= 2 && n10 <= 4 && (n100 < 12 || n100 > 14)) return "дні";
        return "днів";
    }
}
