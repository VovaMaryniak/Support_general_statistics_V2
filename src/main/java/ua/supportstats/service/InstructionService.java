package ua.supportstats.service;

import static ua.supportstats.service.ExcelSheets.norm;

import java.io.InputStream;
import java.net.URI;
import java.time.LocalDate;
import java.util.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.Instruction;
import ua.supportstats.repo.AppUserRepository;
import ua.supportstats.repo.InstructionRepository;
import ua.supportstats.service.ExcelSheets.Col;
import ua.supportstats.service.ExcelSheets.Counter;
import ua.supportstats.service.ExcelSheets.Line;
import ua.supportstats.service.ExcelSheets.SheetData;

/**
 * Робота з інструкціями для користувачів МІС: посилання на інструкцію, відповідальний,
 * дата редагування і технічні вимоги ЕСОЗ, до яких інструкцію оновлено.
 */
@Service
public class InstructionService {
    /** Заповнені поля форми. */
    public record Form(String title, String url, Long responsibleId, LocalDate editedOn, String esoz) {
    }

    private final InstructionRepository repo;
    private final AppUserRepository users;
    private final People people;

    public InstructionService(InstructionRepository repo, AppUserRepository users, People people) {
        this.repo = repo;
        this.users = users;
        this.people = people;
    }

    @Transactional(readOnly = true)
    public List<Instruction> list(String q, Long responsibleId) {
        String query = norm(q);
        return repo.findAllByOrderByEditedOnDescIdDesc().stream()
                .filter(i -> responsibleId == null || (i.getResponsible() != null && i.getResponsible().getId().equals(responsibleId)))
                .filter(i -> query.isEmpty() || norm(i.getTitle() + " " + i.getEsozRequirements() + " " + i.getUrl() + " "
                        + i.getResponsibleLabel()).contains(query))
                .toList();
    }

    @Transactional(readOnly = true)
    public Instruction get(long id) {
        return repo.findById(id).orElseThrow(() -> new IllegalArgumentException("Інструкцію не знайдено"));
    }

    /** Хто може бути відповідальним: активні користувачі. */
    @Transactional(readOnly = true)
    public List<AppUser> responsibles() {
        java.text.Collator uk = java.text.Collator.getInstance(Locale.of("uk", "UA"));
        return users.findAllByOrderByUsername().stream().filter(AppUser::isEnabled)
                .sorted(Comparator.comparing((AppUser u) -> u.getRole() != AppUser.Role.USER).thenComparing(AppUser::getDisplayName, uk))
                .toList();
    }

    @Transactional
    public Instruction create(Form f, AppUser author) {
        Instruction i = new Instruction(author);
        apply(i, f);
        return repo.save(i);
    }

    @Transactional
    public Instruction update(long id, Form f) {
        Instruction i = get(id);
        apply(i, f);
        return repo.save(i);
    }

    @Transactional
    public Instruction delete(long id) {
        Instruction i = get(id);
        repo.delete(i);
        return i;
    }

    private void apply(Instruction i, Form f) {
        String title = clean(f.title());
        if (title.isEmpty()) throw new IllegalArgumentException("Вкажіть назву інструкції");
        if (title.length() > 300) throw new IllegalArgumentException("Назва задовга (до 300 символів)");
        String url = url(f.url());
        if (f.responsibleId() == null) throw new IllegalArgumentException("Оберіть відповідального за інструкцію");
        AppUser r = users.findById(f.responsibleId()).orElseThrow(() -> new IllegalArgumentException("Оберіть відповідального за інструкцію"));
        if (f.editedOn() == null) throw new IllegalArgumentException("Вкажіть дату редагування інструкції");
        if (f.editedOn().isAfter(LocalDate.now().plusDays(1)) || f.editedOn().isBefore(LocalDate.of(2000, 1, 1)))
            throw new IllegalArgumentException("Невірна дата редагування");
        String esoz = f.esoz() == null ? "" : f.esoz().strip();
        if (esoz.length() > 2000) throw new IllegalArgumentException("Опис технічних вимог ЕСОЗ задовгий (до 2000 символів)");
        i.update(title, url, r, f.editedOn(), esoz);
    }

    /** Посилання: лише http(s), щоб воно безпечно відкривалось. «docs.google.com/...» доповнюється https://. */
    static String url(String text) {
        String u = text == null ? "" : text.strip();
        if (u.isEmpty()) throw new IllegalArgumentException("Вкажіть посилання на інструкцію");
        if (!u.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) u = "https://" + u;
        try {
            URI uri = URI.create(u);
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

    // ================================================================ Excel

    private static final Map<String, List<String>> COLS = Map.of(
            "id", List.of("ID", "№"),
            "title", List.of("Назва", "Інструкція", "Назва інструкції"),
            "url", List.of("Посилання", "Посилання на інструкцію", "URL", "Лінк"),
            "responsible", List.of("Відповідальний", "Відповідальна", "Відповідальний(-а)", "Відповідальний за інструкцію"),
            "date", List.of("Дата редагування", "Дата", "Редаговано"),
            "esoz", List.of("Технічні вимоги ЕСОЗ", "Вимоги ЕСОЗ", "ЕСОЗ", "Оновлено до вимог ЕСОЗ"));

    @Transactional(readOnly = true)
    public byte[] export(String q, Long responsibleId) throws Exception {
        List<Object[]> rows = new ArrayList<>();
        for (Instruction i : list(q, responsibleId)) {
            rows.add(new Object[]{i.getId(), i.getTitle(), i.getUrl(),
                    i.getResponsible() != null ? people.label(i.getResponsible()) : i.getResponsibleLabel(),
                    i.getEditedOn(), i.getEsozRequirements()});
        }
        return ExcelSheets.write(new SheetData("Інструкції МІС", List.of(new Col("ID", 7), new Col("Назва", 40),
                new Col("Посилання", 50), new Col("Відповідальний", 26), new Col("Дата редагування", 16),
                new Col("Технічні вимоги ЕСОЗ", 50)), rows));
    }

    /** Імпорт: рядок з ID наявної інструкції оновлює її, інші — додаються (без дублів за посиланням і назвою). */
    public ExcelSheets.Report importFile(InputStream in, AppUser author) throws Exception {
        Counter c = new Counter();
        for (Line l : ExcelSheets.read(in, COLS, Set.of("title", "url", "responsible", "date"))) {
            try {
                Form f = new Form(l.text("title"), l.text("url"), people.find(l.text("responsible")).getId(),
                        l.date("date"), l.has("esoz") ? l.text("esoz") : "");
                Long id = l.has("id") && !l.text("id").isBlank() ? parseId(l.text("id")) : null;
                if (id != null && repo.existsById(id)) {
                    Instruction i = get(id);
                    if (same(i, f)) {
                        c.same();
                    } else {
                        update(id, f);
                        c.updated();
                    }
                    continue;
                }
                String url = url(f.url());
                boolean dup = repo.findAll().stream().anyMatch(i -> i.getUrl().equals(url) && norm(i.getTitle()).equals(norm(f.title())));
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

    private static boolean same(Instruction i, Form f) {
        return i.getTitle().equals(clean(f.title())) && i.getUrl().equals(url(f.url()))
                && i.getResponsible() != null && i.getResponsible().getId().equals(f.responsibleId())
                && i.getEditedOn().equals(f.editedOn()) && i.getEsozRequirements().equals(f.esoz() == null ? "" : f.esoz().strip());
    }

    private static Long parseId(String s) {
        try {
            return (long) Double.parseDouble(s.strip());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
