package ua.supportstats.service;

import java.text.Collator;
import java.util.*;

import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.Interaction;
import ua.supportstats.repo.AppUserRepository;

/**
 * Прив'язка менеджерів у зверненнях до облікових записів. Звернення зберігає id користувача,
 * тому на екрані завжди його поточне ПІБ, а двоє людей з однаковим ім'ям не плутаються.
 * <p>
 * Ім'я, яке надсилає джерело (Jira, Binotel, месенджер, Excel), прив'язується автоматично лише однозначно:
 * за явною прив'язкою, зробленою керівником, або якщо рівно один <b>менеджер</b> має точно таке ПІБ.
 * До керівника відділу звернення автоматично не прив'язуються (лише вручну), бо звернення ведуть менеджери,
 * а керівник може мати таке саме ім'я, як хтось із них.
 * Решту керівник прив'язує вручну на сторінці «Користувачі».
 */
@Service
public class ManagerNameService {
    /** Ім'я у зверненнях, не прив'язане до жодного користувача. */
    public record Unknown(String name, long count) {
    }

    /** Таблиці, де записано, хто вніс запис. */
    private static final List<String> AUTHOR_TABLES = List.of("workoffs", "absences", "direction_members");
    private static final String DISPLAY = "CASE WHEN u.full_name <> '' THEN u.full_name ELSE u.username END";
    private static final String DISPLAY_V = "CASE WHEN v.full_name <> '' THEN v.full_name ELSE v.username END";

    private final JdbcTemplate jdbc;
    private final AppUserRepository users;

    public ManagerNameService(JdbcTemplate jdbc, AppUserRepository users) {
        this.jdbc = jdbc;
        this.users = users;
    }

    /** Користувач для імені із джерела: явна прив'язка, інакше — єдиний користувач з точно таким ПІБ. */
    public Optional<AppUser> find(String name) {
        if (name == null || name.isBlank()) return Optional.empty();
        String n = name.strip();
        List<Long> ids = jdbc.queryForList("SELECT user_id FROM manager_aliases WHERE lower(alias) = lower(?)", Long.class, n);
        if (!ids.isEmpty()) return users.findById(ids.getFirst());
        List<AppUser> same = users.findAllByOrderByUsername().stream()
                .filter(u -> u.getRole() == AppUser.Role.USER && u.getDisplayName().equalsIgnoreCase(n)).toList();
        return same.size() == 1 ? Optional.of(same.getFirst()) : Optional.empty();
    }

    /** Прив'язує звернення до користувача за іменем із джерела, якщо прив'язки ще немає. */
    public void link(Interaction it) {
        if (it.getManagerUser() == null && !it.getManagerRaw().isBlank()) find(it.getManagerRaw()).ifPresent(it::linkManager);
    }

    /** Керівник прив'язав ім'я до користувача: звернення з цим іменем і нові з ним — цього користувача. */
    @Transactional
    public int bind(String name, long userId) {
        AppUser u = users.findById(userId).orElseThrow(() -> new IllegalArgumentException("Користувача не знайдено"));
        if (name == null || name.isBlank()) throw new IllegalArgumentException("Порожнє ім'я");
        int n = jdbc.update("UPDATE interactions SET manager_id = ? WHERE manager_id IS NULL AND manager = ?", u.getId(), name);
        if (name.strip().length() <= 200) {
            jdbc.update("""
                    INSERT INTO manager_aliases (alias, user_id) VALUES (?, ?)
                    ON CONFLICT (lower(alias)) DO UPDATE SET user_id = EXCLUDED.user_id""", name.strip(), u.getId());
        }
        return n;
    }

    /**
     * Прив'язує ще не прив'язані звернення та записи «вніс(-ла)», де ім'я однозначно належить користувачу.
     * Викликається при старті та після додавання/редагування користувачів.
     */
    @Transactional
    public int linkPending() {
        int n = jdbc.update("""
                UPDATE interactions i SET manager_id = a.user_id FROM manager_aliases a
                WHERE i.manager_id IS NULL AND i.manager <> '' AND lower(i.manager) = lower(a.alias)""");
        n += jdbc.update("UPDATE interactions i SET manager_id = u.id FROM app_users u "
                + "WHERE i.manager_id IS NULL AND i.manager <> '' AND u.role = 'USER' AND lower(i.manager) = lower(" + DISPLAY + ") "
                + "AND (SELECT count(*) FROM app_users v WHERE v.role = 'USER' AND lower(" + DISPLAY_V + ") = lower(i.manager)) = 1");
        n += linkDemo();
        // Відпрацювання, відсутності й напрямки вносить лише керівник відділу. Якщо керівник один —
        // записи зі старим текстовим підписом (ПІБ на момент внесення) — його, і показують поточне ПІБ.
        List<Long> heads = jdbc.queryForList("SELECT id FROM app_users WHERE role <> 'USER'", Long.class);
        if (heads.size() == 1) {
            for (String t : AUTHOR_TABLES) {
                n += jdbc.update("UPDATE " + t + " SET created_by_id = ? WHERE created_by_id IS NULL AND created_by <> ''", heads.getFirst());
            }
        }
        for (String t : AUTHOR_TABLES) {
            // ці записи вносить керівник відділу: спершу шукаємо серед керівників
            n += jdbc.update("UPDATE " + t + " t SET created_by_id = u.id FROM app_users u "
                    + "WHERE t.created_by_id IS NULL AND t.created_by <> '' AND u.role <> 'USER' AND lower(t.created_by) = lower(" + DISPLAY + ") "
                    + "AND (SELECT count(*) FROM app_users v WHERE v.role <> 'USER' AND lower(" + DISPLAY_V + ") = lower(t.created_by)) = 1");
            n += jdbc.update("UPDATE " + t + " t SET created_by_id = u.id FROM app_users u "
                    + "WHERE t.created_by_id IS NULL AND t.created_by <> '' AND lower(t.created_by) = lower(" + DISPLAY + ") "
                    + "AND (SELECT count(*) FROM app_users v WHERE lower(" + DISPLAY_V + ") = lower(t.created_by)) = 1");
        }
        return n;
    }

    /**
     * Демонстраційні звернення, створені ще до прив'язки за id (ім'я збережене текстом і нікому однозначно
     * не належить), розподіляються між активними менеджерами: кожне таке ім'я — менеджеру з найменшою
     * кількістю звернень. Справжні звернення із джерел не зачіпаються.
     */
    private int linkDemo() {
        List<Map<String, Object>> pending = jdbc.queryForList("""
                SELECT manager, count(*) AS n FROM interactions
                WHERE manager_id IS NULL AND manager <> '' AND external_id LIKE 'demo-%'
                GROUP BY manager ORDER BY count(*) DESC, manager""");
        if (pending.isEmpty()) return 0;
        Map<Long, Long> load = new LinkedHashMap<>();
        jdbc.query("""
                SELECT u.id, (SELECT count(*) FROM interactions i WHERE i.manager_id = u.id) FROM app_users u
                WHERE u.role = 'USER' AND u.enabled ORDER BY u.id""", rs -> {
            load.put(rs.getLong(1), rs.getLong(2));
        });
        if (load.isEmpty()) return 0;
        int n = 0;
        for (Map<String, Object> p : pending) {
            long userId = Collections.min(load.entrySet(), Map.Entry.comparingByValue()).getKey();
            int k = jdbc.update("UPDATE interactions SET manager_id = ? WHERE manager_id IS NULL AND manager = ? AND external_id LIKE 'demo-%'",
                    userId, p.get("manager"));
            load.merge(userId, (long) k, Long::sum);
            n += k;
        }
        return n;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStart() {
        int n = linkPending();
        if (n > 0) LoggerFactory.getLogger(ManagerNameService.class).info("Прив'язано до користувачів записів: {}", n);
    }

    /** Перед видаленням користувача: зберігаємо його ім'я текстом там, де він згаданий. */
    @Transactional
    public void beforeDelete(AppUser u) {
        jdbc.update("UPDATE interactions SET manager = ? WHERE manager_id = ?", u.getDisplayName(), u.getId());
        for (String t : AUTHOR_TABLES) jdbc.update("UPDATE " + t + " SET created_by = ? WHERE created_by_id = ?", u.getDisplayName(), u.getId());
        jdbc.update("UPDATE instructions SET responsible_name = ? WHERE responsible_id = ?", u.getDisplayName(), u.getId());
        jdbc.update("UPDATE instructions SET created_by = ? WHERE created_by_id = ?", u.getDisplayName(), u.getId());
    }

    /** Варіант фільтра «Менеджер»: ключ (user:&lt;id&gt; або ім'я без прив'язки) і підпис. */
    public record Option(String key, String label) {
    }

    /** Менеджери для фільтра: користувачі, які є у зверненнях, і неприв'язані імена. */
    @Transactional(readOnly = true)
    public List<Option> filterOptions(People people) {
        Map<Long, String> labels = people.labels();
        List<Option> result = new ArrayList<>();
        for (Long id : jdbc.queryForList("SELECT DISTINCT manager_id FROM interactions WHERE manager_id IS NOT NULL", Long.class)) {
            if (labels.containsKey(id)) result.add(new Option(StatsService.USER_KEY + id, labels.get(id)));
        }
        for (Unknown x : unknown()) result.add(new Option(x.name(), x.name()));
        Collator uk = Collator.getInstance(Locale.of("uk", "UA"));
        result.sort(Comparator.comparing(Option::label, uk));
        return result;
    }

    /** Скільки звернень мають ім'я менеджера, не прив'язане до користувача. */
    public long unknownCount() {
        Long n = jdbc.queryForObject("SELECT count(*) FROM interactions WHERE manager_id IS NULL AND manager <> ''", Long.class);
        return n == null ? 0 : n;
    }

    /** Імена у зверненнях без прив'язки до користувача. */
    @Transactional(readOnly = true)
    public List<Unknown> unknown() {
        List<Unknown> result = new ArrayList<>(jdbc.query(
                "SELECT manager, count(*) FROM interactions WHERE manager_id IS NULL AND manager <> '' GROUP BY manager",
                (rs, i) -> new Unknown(rs.getString(1), rs.getLong(2))));
        Collator uk = Collator.getInstance(Locale.of("uk", "UA"));
        result.sort(Comparator.comparing(Unknown::name, uk));
        return result;
    }
}
