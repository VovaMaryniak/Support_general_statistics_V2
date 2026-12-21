package ua.supportstats.service;

import static ua.supportstats.service.ExcelSheets.norm;

import java.io.InputStream;
import java.text.Collator;
import java.util.*;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ua.supportstats.domain.DirectoryItem;
import ua.supportstats.domain.DirectoryItem.Kind;
import ua.supportstats.repo.DirectoryItemRepository;
import ua.supportstats.service.ExcelSheets.Col;
import ua.supportstats.service.ExcelSheets.Counter;
import ua.supportstats.service.ExcelSheets.Line;
import ua.supportstats.service.ExcelSheets.SheetData;

/**
 * Довідники «Категорія користувача» і «Заклад, з якого звертаються». З них менеджери вибирають значення
 * в картці звернення. Записи зіставляються зі зверненнями за текстом (без урахування регістру), тож
 * перейменування оновлює і вже заповнені звернення.
 */
@Service
public class DirectoryService {
    public record Row(DirectoryItem item, long used) {
    }

    private final DirectoryItemRepository repo;
    private final JdbcTemplate jdbc;

    public DirectoryService(DirectoryItemRepository repo, JdbcTemplate jdbc) {
        this.repo = repo;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<Row> all(Kind kind, String q) {
        Map<String, Long> used = usage(kind);
        Collator uk = Collator.getInstance(Locale.of("uk", "UA"));
        String query = norm(q);
        return repo.findByKind(kind).stream()
                .filter(i -> query.isEmpty() || norm(i.getName() + " " + i.getNote()).contains(query))
                .sorted(Comparator.comparing((DirectoryItem i) -> !i.isActive()).thenComparing(DirectoryItem::getName, uk))
                .map(i -> new Row(i, used.getOrDefault(key(i.getName()), 0L))).toList();
    }

    /** Значення, яких ще немає в довіднику, але вони трапляються у зверненнях. */
    @Transactional(readOnly = true)
    public long missingCount(Kind kind) {
        Set<String> known = new HashSet<>();
        repo.findByKind(kind).forEach(i -> known.add(key(i.getName())));
        return usage(kind).keySet().stream().filter(k -> !known.contains(k)).count();
    }

    /** Активні назви — підказки в картці звернення. */
    @Transactional(readOnly = true)
    public List<String> names(Kind kind) {
        return repo.findByKindAndActiveTrueOrderByName(kind).stream().map(DirectoryItem::getName).toList();
    }

    @Transactional
    public DirectoryItem create(Kind kind, String name, String note) {
        String n = clean(kind, name);
        repo.findFirstByKindAndNameIgnoreCase(kind, n).ifPresent(i -> {
            throw new IllegalArgumentException("«" + i.getName() + "» вже є в довіднику" + (i.isActive() ? "" : " (вимкнено — увімкніть у списку)"));
        });
        DirectoryItem i = new DirectoryItem(kind, n);
        i.setNote(note(note));
        return repo.save(i);
    }

    /** Повертає кількість звернень, у яких оновлено назву. */
    @Transactional
    public int update(long id, String name, String note, boolean active) {
        DirectoryItem i = get(id);
        String n = clean(i.getKind(), name);
        repo.findFirstByKindAndNameIgnoreCase(i.getKind(), n).filter(o -> !o.getId().equals(id)).ifPresent(o -> {
            throw new IllegalArgumentException("«" + o.getName() + "» вже є в довіднику");
        });
        int renamed = 0;
        if (!n.equals(i.getName())) {
            String col = i.getKind().column();
            renamed = jdbc.update("UPDATE interactions SET " + col + " = ? WHERE lower(btrim(" + col + ")) = ?", n, key(i.getName()));
        }
        i.setName(n);
        i.setNote(note(note));
        i.setActive(active);
        return renamed;
    }

    /** Прибирає запис лише з довідника — у зверненнях текст лишається. */
    @Transactional
    public String delete(long id) {
        DirectoryItem i = get(id);
        repo.delete(i);
        return i.getName();
    }

    /** Додає до довідника всі значення, які вже трапляються у зверненнях. */
    @Transactional
    public int fillFromInteractions(Kind kind) {
        String col = kind.column();
        Set<String> known = new HashSet<>();
        repo.findByKind(kind).forEach(i -> known.add(key(i.getName())));
        int added = 0;
        for (String v : jdbc.queryForList("SELECT MIN(btrim(" + col + ")) FROM interactions WHERE btrim(" + col + ") <> '' "
                + "AND length(btrim(" + col + ")) <= ? GROUP BY lower(btrim(" + col + "))", String.class, kind.maxLength())) {
            String n = v.replaceAll("\\s+", " ");
            if (known.add(key(n))) {
                repo.save(new DirectoryItem(kind, n));
                added++;
            }
        }
        return added;
    }

    private Map<String, Long> usage(Kind kind) {
        String col = kind.column();
        Map<String, Long> m = new HashMap<>();
        jdbc.query("SELECT lower(btrim(" + col + ")), count(*) FROM interactions WHERE btrim(" + col + ") <> '' GROUP BY 1",
                rs -> { m.put(rs.getString(1).replaceAll("\\s+", " "), rs.getLong(2)); });
        return m;
    }

    private DirectoryItem get(long id) {
        return repo.findById(id).orElseThrow(() -> new IllegalArgumentException("Запис не знайдено"));
    }

    private static String key(String s) {
        return s == null ? "" : s.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static String clean(Kind kind, String name) {
        String n = name == null ? "" : name.strip().replaceAll("\\s+", " ");
        if (n.isEmpty()) throw new IllegalArgumentException("Вкажіть назву");
        if (n.length() > kind.maxLength()) throw new IllegalArgumentException("Назва задовга (максимум " + kind.maxLength() + " символів)");
        return n;
    }

    private static String note(String note) {
        String n = note == null ? "" : note.strip();
        if (n.length() > 500) throw new IllegalArgumentException("Примітка задовга (максимум 500 символів)");
        return n;
    }

    // ================================================================ Excel

    private static final Map<String, List<String>> COLS = Map.of(
            "name", List.of("Назва", "Заклад", "Категорія користувача", "Посада"),
            "note", List.of("Примітка", "Адреса", "Опис"),
            "active", List.of("Стан", "Активна", "Активний"));

    @Transactional(readOnly = true)
    public byte[] export(Kind kind) throws Exception {
        List<Object[]> rows = new ArrayList<>();
        for (Row r : all(kind, "")) {
            rows.add(new Object[]{r.item().getName(), r.item().getNote(), r.item().isActive() ? "Активний" : "Вимкнений", r.used()});
        }
        return ExcelSheets.write(new SheetData(kind == Kind.ORG ? "Заклади" : "Категорії користувачів",
                List.of(new Col("Назва", 45), new Col("Примітка", 40), new Col("Стан", 12), new Col("Звернень", 10)), rows));
    }

    @Transactional
    public ExcelSheets.Report importFile(Kind kind, InputStream in) throws Exception {
        Counter c = new Counter();
        for (Line l : ExcelSheets.read(in, COLS, Set.of("name"))) {
            try {
                String n = clean(kind, l.text("name"));
                DirectoryItem i = repo.findFirstByKindAndNameIgnoreCase(kind, n).orElse(null);
                boolean active = !l.has("active") || l.yes("active", true);
                String note = l.has("note") ? note(l.text("note")) : null;
                if (i == null) {
                    i = new DirectoryItem(kind, n);
                    i.setActive(active);
                    if (note != null) i.setNote(note);
                    repo.save(i);
                    c.created();
                } else if (i.isActive() != active || (note != null && !note.equals(i.getNote()))) {
                    i.setActive(active);
                    if (note != null) i.setNote(note);
                    c.updated();
                } else {
                    c.same();
                }
            } catch (IllegalArgumentException e) {
                c.error(l, e.getMessage());
            }
        }
        return c.report();
    }
}
