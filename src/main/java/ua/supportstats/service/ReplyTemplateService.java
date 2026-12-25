package ua.supportstats.service;

import static ua.supportstats.service.ExcelSheets.norm;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.ReplyTemplate;
import ua.supportstats.repo.ReplyTemplateRepository;
import ua.supportstats.service.ExcelSheets.Col;
import ua.supportstats.service.ExcelSheets.Counter;
import ua.supportstats.service.ExcelSheets.Line;
import ua.supportstats.service.ExcelSheets.SheetData;

/** «Шаблони відповідей»: додають і редагують усі, видаляє автор шаблону або керівник відділу. */
@Service
@Transactional
public class ReplyTemplateService {
    public static final String NO_GROUP = "Без групи";

    public record Form(String title, String group, String body) {
    }

    /** Порядок: popular — найчастіше копіюють, recent — нещодавно змінені, abc — за назвою. */
    public enum Sort { GROUP, POPULAR, RECENT, ABC }

    private final ReplyTemplateRepository repo;

    public ReplyTemplateService(ReplyTemplateRepository repo) {
        this.repo = repo;
    }

    @Transactional(readOnly = true)
    public List<ReplyTemplate> list(String q, String group, Sort sort) {
        String needle = q == null ? "" : q.strip().toLowerCase(Locale.ROOT);
        Comparator<ReplyTemplate> byTitle = Comparator.comparing(t -> t.getTitle().toLowerCase(Locale.ROOT));
        Comparator<ReplyTemplate> order = switch (sort) {
            case POPULAR -> Comparator.comparingInt(ReplyTemplate::getUses).reversed().thenComparing(byTitle);
            case RECENT -> Comparator.comparing(ReplyTemplate::getUpdatedAt).reversed();
            case ABC -> byTitle;
            case GROUP -> Comparator.comparing((ReplyTemplate t) -> !t.isPinned())
                    .thenComparing(t -> t.getGroupName().isBlank() ? "\uffff" : t.getGroupName().toLowerCase(Locale.ROOT))
                    .thenComparing(byTitle);
        };
        return repo.findAll().stream()
                .filter(t -> group == null || group.isBlank() || groupOf(t).equals(group))
                .filter(t -> needle.isEmpty() || (t.getTitle() + "\n" + t.getBody() + "\n" + t.getGroupName()).toLowerCase(Locale.ROOT).contains(needle))
                .sorted(order).toList();
    }

    /** Групи з кількістю шаблонів, за абеткою («Без групи» — останньою). */
    @Transactional(readOnly = true)
    public Map<String, Long> groups() {
        Map<String, Long> m = new LinkedHashMap<>();
        TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        List<ReplyTemplate> all = repo.findAll();
        all.forEach(t -> { if (!t.getGroupName().isBlank()) names.add(t.getGroupName()); });
        names.forEach(n -> m.put(n, all.stream().filter(t -> t.getGroupName().equalsIgnoreCase(n)).count()));
        long none = all.stream().filter(t -> t.getGroupName().isBlank()).count();
        if (none > 0) m.put(NO_GROUP, none);
        return m;
    }

    public static String groupOf(ReplyTemplate t) {
        return t.getGroupName().isBlank() ? NO_GROUP : t.getGroupName();
    }

    @Transactional(readOnly = true)
    public long count() {
        return repo.count();
    }

    @Transactional(readOnly = true)
    public ReplyTemplate get(long id) {
        return repo.findById(id).orElseThrow(() -> new IllegalArgumentException("Шаблон не знайдено"));
    }

    public ReplyTemplate create(Form f, AppUser author) {
        ReplyTemplate t = new ReplyTemplate(author);
        apply(t, f, author);
        return repo.save(t);
    }

    public ReplyTemplate update(long id, Form f, AppUser editor) {
        ReplyTemplate t = get(id);
        apply(t, f, editor);
        return t;
    }

    public ReplyTemplate delete(long id, AppUser actor, boolean admin) {
        ReplyTemplate t = get(id);
        if (!admin && !t.isOwnedBy(actor))
            throw new IllegalArgumentException("Видалити шаблон може його автор (" + t.getAuthorLabel() + ") або керівник відділу");
        repo.delete(t);
        return t;
    }

    public ReplyTemplate togglePin(long id) {
        ReplyTemplate t = get(id);
        t.togglePin();
        return t;
    }

    /** Шаблон скопіювали — для сортування «Найчастіше копіюють». */
    public void used(long id) {
        repo.findById(id).ifPresent(ReplyTemplate::used);
    }

    private void apply(ReplyTemplate t, Form f, AppUser editor) {
        String title = clean(f.title());
        String body = f.body() == null ? "" : f.body().replace("\r\n", "\n").strip();
        String group = clean(f.group());
        if (title.isEmpty()) throw new IllegalArgumentException("Вкажіть назву шаблону");
        if (body.isEmpty()) throw new IllegalArgumentException("Вкажіть текст шаблону");
        if (title.length() > 200) throw new IllegalArgumentException("Назва задовга (до 200 символів)");
        if (body.length() > 4000) throw new IllegalArgumentException("Текст задовгий (до 4000 символів)");
        if (group.length() > 100) throw new IllegalArgumentException("Назва групи задовга (до 100 символів)");
        if (group.equalsIgnoreCase(NO_GROUP)) group = "";
        // однакове написання групи: «уточнення» → «Уточнення», якщо така вже є
        for (ReplyTemplate o : repo.findAll()) if (o.getGroupName().equalsIgnoreCase(group)) { group = o.getGroupName(); break; }
        t.update(title, group, body, editor);
    }

    private static String clean(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").strip();
    }

    // ================================================================ Excel

    private static final Map<String, List<String>> COLS = Map.of(
            "id", List.of("ID", "№"),
            "title", List.of("Назва", "Назва шаблону", "Шаблон"),
            "group", List.of("Група", "Тема", "Категорія"),
            "body", List.of("Текст", "Текст шаблону", "Відповідь", "Текст відповіді"));

    @Transactional(readOnly = true)
    public byte[] export(String q, String group) throws Exception {
        List<Object[]> rows = new ArrayList<>();
        for (ReplyTemplate t : list(q, group, Sort.GROUP))
            rows.add(new Object[]{t.getId(), t.getGroupName(), t.getTitle(), t.getBody(), t.getUses(), t.getAuthorLabel()});
        return ExcelSheets.write(new SheetData("Шаблони відповідей", List.of(new Col("ID", 7), new Col("Група", 22),
                new Col("Назва", 34), new Col("Текст", 90), new Col("Скопійовано разів", 12), new Col("Автор", 24)), rows));
    }

    /** Рядок з ID наявного шаблону оновлює його; інші додаються (без дублів за назвою й текстом). */
    public ExcelSheets.Report importFile(InputStream in, AppUser author) throws Exception {
        Counter c = new Counter();
        for (Line l : ExcelSheets.read(in, COLS, Set.of("title", "body"))) {
            try {
                Form f = new Form(l.text("title"), l.has("group") ? l.text("group") : "", l.text("body"));
                Long id = null;
                if (l.has("id") && !l.text("id").isBlank()) {
                    try {
                        id = (long) Double.parseDouble(l.text("id").strip());
                    } catch (NumberFormatException e) {
                        throw new IllegalArgumentException("Невірний ID: " + l.text("id"));
                    }
                }
                if (id != null && repo.existsById(id)) {
                    ReplyTemplate t = get(id);
                    if (t.getTitle().equals(clean(f.title())) && t.getBody().equals(f.body().replace("\r\n", "\n").strip())
                            && t.getGroupName().equalsIgnoreCase(clean(f.group()))) c.same();
                    else {
                        update(id, f, author);
                        c.updated();
                    }
                    continue;
                }
                boolean dup = repo.findAll().stream().anyMatch(t -> norm(t.getTitle()).equals(norm(f.title())) && norm(t.getBody()).equals(norm(f.body())));
                if (dup) {
                    c.same();
                    continue;
                }
                create(f, author);
                c.created();
            } catch (IllegalArgumentException e) {
                c.error(l, e.getMessage());
            }
        }
        return c.report();
    }
}
