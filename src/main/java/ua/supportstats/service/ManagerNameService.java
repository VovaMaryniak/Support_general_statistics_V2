package ua.supportstats.service;

import java.text.Collator;
import java.util.*;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ua.supportstats.domain.AppUser;
import ua.supportstats.repo.AppUserRepository;

/**
 * Узгоджує імена менеджерів у зверненнях з користувачами програми. У зверненні ім'я зберігається текстом
 * (так його передають Jira, Binotel, месенджери, Excel), тому:
 * <ul>
 *   <li>при зміні ПІБ або логіна користувача його старе ім'я в усіх зверненнях замінюється новим;</li>
 *   <li>старе ім'я запам'ятовується як «інше ім'я» — нові звернення з ним одразу отримують поточне ім'я;</li>
 *   <li>імена, яким не відповідає жоден користувач, керівник може прив'язати до потрібного користувача.</li>
 * </ul>
 */
@Service
public class ManagerNameService {
    /** Ім'я у зверненнях без відповідного користувача; suggestion — ймовірний користувач (може бути null). */
    public record Unknown(String name, long count, AppUser suggestion) {
    }

    /** Таблиці, де текстом записано, хто вніс запис (керівник відділу або менеджер). */
    private static final List<String> AUTHOR_TABLES = List.of("workoffs", "absences", "direction_members");

    private final JdbcTemplate jdbc;
    private final AppUserRepository users;

    public ManagerNameService(JdbcTemplate jdbc, AppUserRepository users) {
        this.jdbc = jdbc;
        this.users = users;
    }

    /** Поточне ім'я користувача для імені із джерела (якщо це його інше ім'я), інакше — без змін. */
    public String resolve(String name) {
        if (name == null || name.isBlank()) return name;
        String n = name.strip();
        List<AppUser> all = users.findAllByOrderByUsername();
        for (AppUser u : all) {
            if (!u.getDisplayName().equalsIgnoreCase(n)) continue;
            if (u.getRole() == AppUser.Role.USER) return u.getDisplayName();
            // ім'я керівника відділу: якщо воно однозначно відповідає менеджеру — звернення його
            AppUser m = suggestAmong(n, all.stream().filter(x -> x.getRole() == AppUser.Role.USER).toList());
            return m != null ? m.getDisplayName() : u.getDisplayName();
        }
        List<Long> ids = jdbc.queryForList("SELECT user_id FROM manager_aliases WHERE lower(alias) = lower(?)", Long.class, n);
        if (ids.isEmpty()) return name;
        return users.findById(ids.getFirst()).map(AppUser::getDisplayName).orElse(name);
    }

    /** Користувача перейменовано: оновлюємо звернення і запам'ятовуємо старе ім'я. */
    @Transactional
    public int renamed(AppUser user, String oldName) {
        String now = user.getDisplayName();
        if (oldName == null || oldName.isBlank() || oldName.equals(now)) return 0;
        int n = jdbc.update("UPDATE interactions SET manager = ? WHERE manager = ?", now, oldName);
        for (String table : AUTHOR_TABLES) jdbc.update("UPDATE " + table + " SET created_by = ? WHERE created_by = ?", now, oldName);
        jdbc.update("UPDATE ba_requests SET manager_name = ? WHERE manager_id = ?", now, user.getId());
        remember(oldName, user);
        return n;
    }

    /** Прив'язує ім'я зі звернень до користувача: звернення переписуються на його поточне ім'я. */
    @Transactional
    public int bind(String name, long userId) {
        AppUser u = users.findById(userId).orElseThrow(() -> new IllegalArgumentException("Користувача не знайдено"));
        if (name == null || name.isBlank()) throw new IllegalArgumentException("Порожнє ім'я");
        int n = jdbc.update("UPDATE interactions SET manager = ? WHERE manager = ?", u.getDisplayName(), name);
        remember(name, u);
        return n;
    }

    private void remember(String alias, AppUser u) {
        String a = alias.strip();
        if (a.isEmpty() || a.length() > 200 || a.equalsIgnoreCase(u.getDisplayName())) return;
        // ім'я, яке зараз належить іншому користувачу, не робимо псевдонімом
        for (AppUser other : users.findAllByOrderByUsername()) {
            if (!other.getId().equals(u.getId()) && other.getDisplayName().equalsIgnoreCase(a)) return;
        }
        jdbc.update("""
                INSERT INTO manager_aliases (alias, user_id) VALUES (?, ?)
                ON CONFLICT (lower(alias)) DO UPDATE SET user_id = EXCLUDED.user_id""", a, u.getId());
    }

    /** Імена у зверненнях, яким не відповідає жоден користувач, з підказкою, чиє це ім'я. */
    @Transactional(readOnly = true)
    public List<Unknown> unknown() {
        List<AppUser> all = users.findAllByOrderByUsername();
        List<AppUser> managers = all.stream().filter(u -> u.getRole() == AppUser.Role.USER).toList();
        Map<String, AppUser> byName = new HashMap<>();
        for (AppUser u : all) byName.putIfAbsent(u.getDisplayName().toLowerCase(Locale.ROOT), u);
        List<Unknown> result = new ArrayList<>();
        jdbc.query("SELECT manager, count(*) FROM interactions WHERE manager <> '' GROUP BY manager", rs -> {
            String name = rs.getString(1);
            AppUser owner = byName.get(name.toLowerCase(Locale.ROOT));
            if (owner == null) {
                result.add(new Unknown(name, rs.getLong(2), suggest(name, all)));
            } else if (owner.getRole() != AppUser.Role.USER) {
                // Ім'я збігається з керівником відділу, але звернення ведуть менеджери: якщо є менеджер,
                // чиє ім'я однозначно відповідає (Оксана Кожушко → Оксана), — це його старе ім'я
                AppUser m = suggestAmong(name, managers);
                if (m != null && !m.getId().equals(owner.getId())) result.add(new Unknown(name, rs.getLong(2), m));
            }
        });
        Collator uk = Collator.getInstance(Locale.of("uk", "UA"));
        result.sort(Comparator.comparing(Unknown::name, uk));
        return result;
    }

    /**
     * Автоматично переписує звернення зі старими іменами на поточні імена користувачів
     * («Володимир Мариняк» → «Володимир»). Запускається при старті програми і після кожної зміни користувачів.
     * Ім'я не чіпається, якщо підказка неоднозначна або на того самого користувача претендують кілька різних імен.
     *
     * @return скільки імен оновлено
     */
    @Transactional
    public int autoUpdate() {
        List<Unknown> list = unknown();
        Map<Long, Long> perUser = new HashMap<>();
        for (Unknown x : list) if (x.suggestion() != null) perUser.merge(x.suggestion().getId(), 1L, Long::sum);
        int names = 0;
        for (Unknown x : list) {
            if (x.suggestion() == null || perUser.get(x.suggestion().getId()) > 1) continue;
            bind(x.name(), x.suggestion().getId());
            names++;
        }
        return names + updateAuthors();
    }

    /** «Хто вніс» зі старим ПІБ → поточне ім'я користувача (якщо його однозначно впізнано). */
    private int updateAuthors() {
        List<AppUser> all = users.findAllByOrderByUsername();
        Set<String> known = new HashSet<>();
        for (AppUser u : all) known.add(u.getDisplayName().toLowerCase(Locale.ROOT));
        int n = 0;
        for (String table : AUTHOR_TABLES) {
            for (String name : jdbc.queryForList("SELECT DISTINCT created_by FROM " + table + " WHERE created_by <> ''", String.class)) {
                if (known.contains(name.toLowerCase(Locale.ROOT))) continue;
                AppUser u = suggest(name, all);
                if (u == null) continue;
                n += jdbc.update("UPDATE " + table + " SET created_by = ? WHERE created_by = ?", u.getDisplayName(), name) > 0 ? 1 : 0;
            }
        }
        return n;
    }

    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    public void onStart() {
        int n = autoUpdate();
        if (n > 0) org.slf4j.LoggerFactory.getLogger(ManagerNameService.class).info("Оновлено імена менеджерів у зверненнях: {}", n);
    }

    /**
     * Підказка: користувач з таким самим іншим ім'ям, або єдиний, чиє ім'я/логін збігається з початком
     * чи кінцем імені («Володимир» ↔ «Володимир Мариняк», «Мариняк» ↔ «Володимир Мариняк»).
     */
    private AppUser suggest(String name, List<AppUser> all) {
        List<Long> ids = jdbc.queryForList("SELECT user_id FROM manager_aliases WHERE lower(alias) = lower(?)", Long.class, name);
        if (!ids.isEmpty()) {
            for (AppUser u : all) if (u.getId().equals(ids.getFirst())) return u;
        }
        return suggestAmong(name, all);
    }

    private static AppUser suggestAmong(String name, List<AppUser> candidates) {
        String n = norm(name);
        AppUser found = null;
        for (AppUser u : candidates) {
            if (matches(n, norm(u.getDisplayName())) || matches(n, norm(u.getUsername()))) {
                if (found != null) return null; // неоднозначно — хай вирішить людина
                found = u;
            }
        }
        return found;
    }

    private static boolean matches(String a, String b) {
        if (a.isEmpty() || b.isEmpty() || a.equals(b)) return !a.isEmpty() && a.equals(b);
        String shorter = a.length() < b.length() ? a : b;
        String longer = a.length() < b.length() ? b : a;
        return longer.startsWith(shorter + " ") || longer.endsWith(" " + shorter);
    }

    private static String norm(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").strip().toLowerCase(Locale.ROOT);
    }
}
