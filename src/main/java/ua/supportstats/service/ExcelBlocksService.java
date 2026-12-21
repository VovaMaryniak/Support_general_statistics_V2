package ua.supportstats.service;

import static ua.supportstats.service.ExcelSheets.norm;

import java.io.InputStream;
import java.time.*;
import java.util.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.*;
import ua.supportstats.repo.*;
import ua.supportstats.service.ExcelSheets.Col;
import ua.supportstats.service.ExcelSheets.Counter;
import ua.supportstats.service.ExcelSheets.Line;
import ua.supportstats.service.ExcelSheets.SheetData;

/**
 * Експорт та імпорт Excel для розділів: категорії, користувачі, відсутність, відпрацювання,
 * запити до БА, напрямки звернень, журнал синхронізації. Файл експорту одразу є шаблоном імпорту:
 * його можна відредагувати й завантажити назад — наявні записи не дублюються.
 * Імпорт навмисно без спільної транзакції: кожен рядок зберігається окремо, тож помилка
 * в одному рядку не скасовує решту.
 */
@Service
public class ExcelBlocksService {
    private final CategoryService categoryService;
    private final CategoryRepository categories;
    private final UserService userService;
    private final UserSessions sessions;
    private final AppUserRepository users;
    private final AbsenceService absenceService;
    private final AbsenceRepository absences;
    private final WorkoffService workoffService;
    private final BaRequestService requestService;
    private final BaRequestRepository requests;
    private final DirectionService directionService;
    private final DirectionMemberRepository members;
    private final SyncLogRepository syncLogs;
    private final ZoneId zone;
    private final People people;

    public ExcelBlocksService(People people, CategoryService categoryService, CategoryRepository categories, UserService userService,
                              UserSessions sessions, AppUserRepository users, AbsenceService absenceService,
                              AbsenceRepository absences, WorkoffService workoffService, BaRequestService requestService,
                              BaRequestRepository requests, DirectionService directionService,
                              DirectionMemberRepository members, SyncLogRepository syncLogs, AppProperties props) {
        this.categoryService = categoryService;
        this.categories = categories;
        this.userService = userService;
        this.sessions = sessions;
        this.users = users;
        this.absenceService = absenceService;
        this.absences = absences;
        this.workoffService = workoffService;
        this.requestService = requestService;
        this.requests = requests;
        this.directionService = directionService;
        this.members = members;
        this.syncLogs = syncLogs;
        this.zone = props.timeZone();
        this.people = people;
    }

    // ================================================================ Категорії питань

    private static final Map<String, List<String>> CATEGORY_COLS = Map.of(
            "name", List.of("Назва", "Категорія", "Назва категорії"),
            "active", List.of("Стан", "Статус", "Активна"));

    @Transactional(readOnly = true)
    public byte[] exportCategories() throws Exception {
        List<Object[]> rows = new ArrayList<>();
        for (var r : categoryService.all()) {
            rows.add(new Object[]{r.category().getName(), r.category().isActive() ? "Активна" : "Вимкнена", r.used()});
        }
        return ExcelSheets.write(new SheetData("Категорії",
                List.of(new Col("Назва", 40), new Col("Стан", 14), new Col("Звернень", 12)), rows));
    }

    public ExcelSheets.Report importCategories(InputStream in) throws Exception {
        Counter c = new Counter();
        for (Line l : ExcelSheets.read(in, CATEGORY_COLS, Set.of("name"))) {
            try {
                String name = l.text("name");
                if (name.isBlank()) throw new IllegalArgumentException("порожня назва");
                var existing = categories.findByNameIgnoreCase(name.strip().replaceAll("\\s+", " "));
                if (existing.isPresent()) {
                    Category cat = existing.get();
                    boolean active = l.yes("active", cat.isActive());
                    if (active == cat.isActive()) c.same();
                    else {
                        categoryService.update(cat.getId(), cat.getName(), active);
                        c.updated();
                    }
                } else {
                    Category cat = categoryService.create(name);
                    if (!l.yes("active", true)) categoryService.update(cat.getId(), cat.getName(), false);
                    c.created();
                }
            } catch (IllegalArgumentException e) {
                c.error(l, e.getMessage());
            }
        }
        return c.report();
    }

    // ================================================================ Користувачі

    private static final Map<String, List<String>> USER_COLS = Map.of(
            "login", List.of("Логін", "Login"),
            "name", List.of("ПІБ", "Ім'я та прізвище", "Ім'я"),
            "role", List.of("Роль"),
            "access", List.of("Доступ", "Стан"),
            "password", List.of("Новий пароль", "Пароль"));

    @Transactional(readOnly = true)
    public byte[] exportUsers() throws Exception {
        List<Object[]> rows = new ArrayList<>();
        for (AppUser u : userService.all()) {
            rows.add(new Object[]{u.getUsername(), u.getFullName(), u.getRole().getLabel(), u.isEnabled() ? "Активний" : "Вимкнений",
                    "", u.getLastLoginAt() == null ? null : LocalDateTime.ofInstant(u.getLastLoginAt(), zone)});
        }
        return ExcelSheets.write(new SheetData("Користувачі", List.of(new Col("Логін", 18), new Col("ПІБ", 28),
                new Col("Роль", 36), new Col("Доступ", 12), new Col("Новий пароль", 18), new Col("Останній вхід", 17)), rows));
    }

    /** Новий логін — створює користувача (потрібен пароль), наявний — оновлює ПІБ, роль, доступ і пароль (якщо вказано). */
    public ExcelSheets.Report importUsers(InputStream in, String currentUser) throws Exception {
        Counter c = new Counter();
        for (Line l : ExcelSheets.read(in, USER_COLS, Set.of("login"))) {
            try {
                String login = l.text("login");
                if (login.isBlank()) throw new IllegalArgumentException("порожній логін");
                String password = l.text("password");
                AppUser u = users.findByUsernameIgnoreCase(login).orElse(null);
                if (u == null) {
                    if (password.isBlank()) throw new IllegalArgumentException("для нового користувача «" + login + "» вкажіть пароль");
                    AppUser created = userService.create(login, l.text("name"), password, role(l.text("role"), AppUser.Role.USER));
                    if (!l.yes("access", true)) userService.update(created.getId(), null, created.getFullName(), created.getRole(), false, currentUser);
                    c.created();
                    continue;
                }
                String name = l.has("name") ? l.text("name") : u.getFullName();
                AppUser.Role role = role(l.text("role"), u.getRole());
                boolean enabled = l.yes("access", u.isEnabled());
                boolean changed = !name.equals(u.getFullName()) || role != u.getRole() || enabled != u.isEnabled() || !password.isBlank();
                if (!changed) {
                    c.same();
                    continue;
                }
                boolean security = role != u.getRole() || enabled != u.isEnabled() || !password.isBlank();
                userService.update(u.getId(), null, name, role, enabled, currentUser);
                if (!password.isBlank()) userService.setPassword(u.getId(), password);
                if (security && !u.getUsername().equalsIgnoreCase(currentUser)) sessions.expire(u.getUsername());
                c.updated();
            } catch (IllegalArgumentException e) {
                c.error(l, e.getMessage());
            }
        }
        return c.report();
    }

    private static AppUser.Role role(String text, AppUser.Role def) {
        String t = norm(text);
        if (t.isBlank()) return def;
        for (AppUser.Role r : AppUser.Role.values()) if (norm(r.getLabel()).equals(t) || r.name().equalsIgnoreCase(t)) return r;
        if (t.startsWith("керівник") || t.equals("адміністратор") || t.equals("admin")) return AppUser.Role.ADMIN;
        if (t.startsWith("менеджер") || t.equals("користувач") || t.equals("user")) return AppUser.Role.USER;
        throw new IllegalArgumentException("невідома роль «" + text + "»");
    }

    /** Користувач за логіном, «ПІБ (логін)» або однозначним ПІБ. */
    private AppUser person(String text) {
        return people.find(text);
    }

    // ================================================================ Відсутність менеджерів

    private static final Map<String, List<String>> ABSENCE_COLS = Map.of(
            "manager", List.of("Менеджер", "Працівник", "ПІБ"),
            "type", List.of("Статус", "Тип"),
            "from", List.of("З", "Початок", "Дата з", "Дата"),
            "to", List.of("По", "Кінець", "До", "Дата по"),
            "comment", List.of("Коментар"));

    @Transactional(readOnly = true)
    public byte[] exportAbsences(Long managerId, YearMonth month) throws Exception {
        List<Object[]> rows = new ArrayList<>();
        for (var r : absenceService.list(managerId, month)) {
            Absence a = r.absence();
            Object from, to;
            if (a.getType().isWholeDays()) {
                from = a.getStartAt().atZone(zone).toLocalDate();
                to = a.getEndAt().atZone(zone).minusNanos(1).toLocalDate();
            } else {
                from = LocalDateTime.ofInstant(a.getStartAt(), zone);
                to = LocalDateTime.ofInstant(a.getEndAt(), zone);
            }
            rows.add(new Object[]{people.label(a.getUser()), a.getType().getLabel(), from, to, r.period(), a.getComment(), a.getCreatedBy()});
        }
        return ExcelSheets.write(new SheetData("Відсутність", List.of(new Col("Менеджер", 26), new Col("Статус", 30),
                new Col("З", 17), new Col("По", 17), new Col("Період", 30), new Col("Коментар", 36), new Col("Додав(-ла)", 22)), rows));
    }

    public ExcelSheets.Report importAbsences(InputStream in, AppUser author) throws Exception {
        Counter c = new Counter();
        for (Line l : ExcelSheets.read(in, ABSENCE_COLS, Set.of("manager", "type", "from"))) {
            try {
                AppUser u = person(l.text("manager"));
                Absence.Type type = absenceType(l.text("type"));
                LocalDateTime from = l.dateTime("from");
                LocalDateTime to = l.dateTime("to");
                if (from == null) throw new IllegalArgumentException("не вказано дату початку");
                Instant start, end;
                if (type.isWholeDays()) {
                    LocalDate last = to == null ? from.toLocalDate() : to.toLocalDate();
                    start = from.toLocalDate().atStartOfDay(zone).toInstant();
                    end = last.plusDays(1).atStartOfDay(zone).toInstant();
                } else {
                    if (to == null) throw new IllegalArgumentException("для «" + type.getLabel() + "» вкажіть дату й час кінця");
                    start = from.atZone(zone).toInstant();
                    end = to.atZone(zone).toInstant();
                }
                boolean dup = absences.overlappingForUser(u.getId(), start, end).stream()
                        .anyMatch(a -> a.getType() == type && a.getStartAt().equals(start) && a.getEndAt().equals(end));
                if (dup) {
                    c.same();
                    continue;
                }
                if (type.isWholeDays()) {
                    absenceService.create(u.getId(), type, from.toLocalDate(), to == null ? null : to.toLocalDate(), null, null, l.text("comment"), author);
                } else {
                    absenceService.create(u.getId(), type, null, null, from, to, l.text("comment"), author);
                }
                c.created();
            } catch (IllegalArgumentException e) {
                c.error(l, e.getMessage());
            }
        }
        return c.report();
    }

    private static Absence.Type absenceType(String text) {
        String t = norm(text);
        for (Absence.Type x : Absence.Type.values()) if (norm(x.getLabel()).equals(t) || x.name().equalsIgnoreCase(t)) return x;
        if (t.startsWith("вихідн")) return Absence.Type.DAY_OFF;
        if (t.startsWith("відпуст")) return Absence.Type.VACATION;
        if (t.startsWith("відсутн") || t.startsWith("був відсутн")) return Absence.Type.ABSENT;
        throw new IllegalArgumentException("невідомий статус «" + text + "» (Вихідний, Відпустка або Був відсутній в зазначений час)");
    }

    // ================================================================ Відпрацювання

    private static final Map<String, List<String>> WORKOFF_COLS = Map.of(
            "date", List.of("Дата"),
            "manager", List.of("Менеджер", "Працівник", "ПІБ"),
            "kind", List.of("Запис", "Тип"),
            "hours", List.of("Години", "Год"),
            "minutes", List.of("Хвилини", "Хв"),
            "comment", List.of("Коментар"));

    @Transactional(readOnly = true)
    public byte[] exportWorkoffs(Long managerId) throws Exception {
        List<Object[]> rows = new ArrayList<>();
        for (Workoff w : workoffService.list(managerId)) {
            rows.add(new Object[]{w.getDate(), people.label(w.getUser()), w.getKind().getLabel(), w.getMinutes() / 60,
                    w.getMinutes() % 60, w.getComment(), w.getCreatedBy()});
        }
        List<Object[]> sum = new ArrayList<>();
        for (var b : workoffService.balances()) {
            if (managerId != null && !b.user().getId().equals(managerId)) continue;
            sum.add(new Object[]{people.label(b.user()), b.owedText(), b.workedText(), b.hasDebt() ? b.remainingText() : "—",
                    b.hasDebt() ? "Має години до відпрацювання" : "Немає боргу",
                    b.earnedText(), b.usedText(), b.hasOvertime() ? b.availableText() : "—"});
        }
        return ExcelSheets.write(
                new SheetData("Відпрацювання та напрацювання", List.of(new Col("Дата", 12), new Col("Менеджер", 26), new Col("Запис", 26),
                        new Col("Години", 9), new Col("Хвилини", 9), new Col("Коментар", 40), new Col("Вніс(-ла)", 22)), rows),
                new SheetData("Підсумок", List.of(new Col("Менеджер", 26), new Col("Нараховано", 14), new Col("Відпрацьовано", 14),
                        new Col("Залишилось", 14), new Col("Стан", 30), new Col("Напрацьовано", 14),
                        new Col("Використано напрацювань", 16), new Col("Залишок напрацювань", 16)), sum));
    }

    public ExcelSheets.Report importWorkoffs(InputStream in, AppUser author) throws Exception {
        Counter c = new Counter();
        for (Line l : ExcelSheets.read(in, WORKOFF_COLS, Set.of("date", "manager", "kind"))) {
            try {
                AppUser u = person(l.text("manager"));
                Workoff.Kind kind = workoffKind(l.text("kind"));
                LocalDate date = l.date("date");
                int h = l.integer("hours"), m = l.integer("minutes");
                String comment = l.text("comment");
                boolean dup = workoffService.list(u.getId()).stream().anyMatch(w -> w.getKind() == kind && w.getDate().equals(date)
                        && w.getMinutes() == h * 60 + m && w.getComment().equals(comment.strip()));
                if (dup) {
                    c.same();
                    continue;
                }
                workoffService.create(u.getId(), kind, date, h, m, comment, author);
                c.created();
            } catch (IllegalArgumentException e) {
                c.error(l, e.getMessage());
            }
        }
        return c.report();
    }

    private static Workoff.Kind workoffKind(String text) {
        String t = norm(text);
        for (Workoff.Kind k : Workoff.Kind.values()) if (norm(k.getLabel()).equals(t) || k.name().equalsIgnoreCase(t)) return k;
        if (t.startsWith("борг") || t.startsWith("години до") || t.startsWith("потрібно")) return Workoff.Kind.OWED;
        if (t.startsWith("відпрацьов") || t.startsWith("відпрацюв")) return Workoff.Kind.WORKED;
        if (t.startsWith("використ") || t.startsWith("відгул")) return Workoff.Kind.USED;
        if (t.startsWith("напрацюв") || t.startsWith("напрацьов") || t.startsWith("понаднорм")) return Workoff.Kind.EARNED;
        throw new IllegalArgumentException("невідомий запис «" + text
                + "» (Години до відпрацювання, Відпрацювання, Напрацювання або Використано напрацювання)");
    }

    // ================================================================ Запити до БА

    private static final Map<String, List<String>> REQUEST_COLS = Map.ofEntries(
            Map.entry("date", List.of("Дата")),
            Map.entry("requestDate", List.of("Дата звернення")),
            Map.entry("phone", List.of("Телефон ініціатора", "Телефон")),
            Map.entry("receiver", List.of("Менеджер, який отримав запит", "Отримав запит")),
            Map.entry("org", List.of("Заклад")),
            Map.entry("from", List.of("Від кого", "Контактна особа")),
            Map.entry("text", List.of("Запит")),
            Map.entry("manager", List.of("Менеджер")),
            Map.entry("status", List.of("Статус")),
            Map.entry("decided", List.of("Дата рішення")),
            Map.entry("decision", List.of("Коментар до рішення", "Коментар")));

    /**
     * Імпорт запитів. Менеджер імпортує лише власні запити; керівник відділу — будь-чиї (колонка «Менеджер»).
     * Наявний запит (той самий менеджер, заклад, від кого і текст) оновлює статус і коментар до рішення.
     */
    public ExcelSheets.Report importRequests(InputStream in, AppUser actor, boolean admin) throws Exception {
        Counter c = new Counter();
        List<BaRequest> all = new ArrayList<>(requests.findAll());
        for (Line l : ExcelSheets.read(in, REQUEST_COLS, Set.of("text"))) {
            try {
                AppUser owner = admin && !l.text("manager").isBlank() ? person(l.text("manager")) : actor;
                String org = l.text("org"), from = l.text("from"), text = l.text("text");
                if (text.isBlank()) throw new IllegalArgumentException("порожній запит");
                BaRequest.Status status = l.text("status").isBlank() ? null : requestStatus(l.text("status"));
                String decision = l.text("decision");
                BaRequest existing = all.stream().filter(r -> r.isOwnedBy(owner) && norm(r.getEstablishment()).equals(norm(org))
                        && norm(r.getContactPerson()).equals(norm(from)) && norm(r.getText()).equals(norm(text))).findFirst().orElse(null);
                if (existing != null) {
                    boolean statusChanged = status != null && status != existing.getStatus();
                    boolean commentChanged = l.has("decision") && !decision.equals(existing.getDecisionComment());
                    if (!statusChanged && !commentChanged) {
                        c.same();
                        continue;
                    }
                    requestService.update(existing.getId(), actor, admin, existing.getEstablishment(), existing.getContactPerson(),
                            existing.getText(), status == null ? existing.getStatus() : status,
                            l.has("decision") ? decision : existing.getDecisionComment());
                    c.updated();
                    continue;
                }
                LocalDate reqDate = l.has("requestDate") ? l.date("requestDate") : null;
                if (reqDate == null && l.has("date") && l.dateTime("date") != null) reqDate = l.dateTime("date").toLocalDate();
                Long receiver = l.has("receiver") && !l.text("receiver").isBlank() ? person(l.text("receiver")).getId() : null;
                BaRequest r = requestService.create(owner, org, from, text,
                        new BaRequestService.Details(reqDate, l.has("phone") ? l.text("phone") : "", receiver));
                LocalDateTime created = l.dateTime("date");
                if (created != null) r.setCreatedAt(created.atZone(zone).toInstant());
                if (status != null) r.setStatus(status);
                LocalDateTime decided = l.dateTime("decided");
                if (decided != null) r.setDecidedAt(decided.atZone(zone).toInstant());
                if (!decision.isBlank()) r.setDecisionComment(decision);
                all.add(requests.save(r));
                c.created();
            } catch (IllegalArgumentException e) {
                c.error(l, e.getMessage());
            }
        }
        return c.report();
    }

    private static BaRequest.Status requestStatus(String text) {
        String t = norm(text);
        for (BaRequest.Status s : BaRequest.Status.values()) if (norm(s.getLabel()).equals(t) || s.name().equalsIgnoreCase(t)) return s;
        for (BaRequest.Status s : BaRequest.Status.values()) if (norm(s.getShortLabel()).equals(t)) return s;
        if (t.startsWith("прийн")) return BaRequest.Status.ACCEPTED;
        if (t.startsWith("відхил")) return BaRequest.Status.REJECTED;
        if (t.startsWith("на розгляді в ба") || t.startsWith("розгляд в ба") || t.startsWith("в ба")) return BaRequest.Status.IN_REVIEW;
        if (t.startsWith("очіку") || t.startsWith("на розгляд") || t.startsWith("нов")) return BaRequest.Status.NEW;
        throw new IllegalArgumentException("невідомий статус «" + text + "» (Очікує обговорення з БА, На розгляді в БА, "
                + "Відхилено в результаті обговорення з БА або Прийнято в результаті обговорення з БА)");
    }

    // ================================================================ Напрямки звернень

    private static final Map<String, List<String>> DIRECTION_COLS = Map.of(
            "direction", List.of("Напрямок", "Джерело"),
            "order", List.of("Порядок", "№"),
            "manager", List.of("Менеджер", "Відповідальний"));

    @Transactional(readOnly = true)
    public byte[] exportDirections() throws Exception {
        List<Object[]> rows = new ArrayList<>();
        for (var d : directionService.all()) {
            int i = 1;
            for (var m : d.members()) {
                rows.add(new Object[]{d.source().getLabel(), i, people.label(m.member().getUser()), i == 1 ? "основний" : "заміна",
                        m.absence() == null ? "працює" : m.absence().getType().getLabel()});
                i++;
            }
        }
        List<Object[]> settings = new ArrayList<>();
        for (var d : directionService.all()) {
            settings.add(new Object[]{d.source().getLabel(), d.autoAssign() ? "Так" : "Ні", d.mode().getLabel()});
        }
        return ExcelSheets.write(
                new SheetData("Відповідальні", List.of(new Col("Напрямок", 28), new Col("Порядок", 10), new Col("Менеджер", 26),
                        new Col("Роль", 12), new Col("Зараз", 30)), rows),
                new SheetData("Налаштування", List.of(new Col("Напрямок", 28), new Col("Автопризначення", 16), new Col("Режим", 60)), settings));
    }

    /** Додає відповідальних у порядку з файлу; наявні призначення не змінює. */
    public ExcelSheets.Report importDirections(InputStream in, AppUser author) throws Exception {
        Counter c = new Counter();
        List<Line> lines = new ArrayList<>(ExcelSheets.read(in, DIRECTION_COLS, Set.of("direction", "manager")));
        lines.sort(Comparator.comparingInt((Line l) -> {
            try {
                return l.integer("order");
            } catch (IllegalArgumentException e) {
                return Integer.MAX_VALUE;
            }
        }));
        for (Line l : lines) {
            try {
                Source s = direction(l.text("direction"));
                AppUser u = person(l.text("manager"));
                if (members.findBySourceAndUserId(s, u.getId()).isPresent()) {
                    c.same();
                    continue;
                }
                directionService.add(s, u.getId(), author);
                c.created();
            } catch (IllegalArgumentException e) {
                c.error(l, e.getMessage());
            }
        }
        return c.report();
    }

    private static Source direction(String text) {
        String t = norm(text);
        if (t.startsWith("outlook") || t.equals("пошта")) return Source.OUTLOOK;
        if (t.startsWith("jira")) return Source.JIRA;
        throw new IllegalArgumentException("невідомий напрямок «" + text + "» (Outlook або Jira Service Management)");
    }

    // ================================================================ Журнал синхронізації

    @Transactional(readOnly = true)
    public byte[] exportSyncLog() throws Exception {
        List<Object[]> rows = new ArrayList<>();
        for (SyncLog s : syncLogs.findAll(org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "startedAt"))) {
            rows.add(new Object[]{s.getSource().getLabel(), LocalDateTime.ofInstant(s.getStartedAt(), zone),
                    s.getFinishedAt() == null ? null : LocalDateTime.ofInstant(s.getFinishedAt(), zone),
                    switch (s.getStatus()) { case SUCCESS -> "Успішно"; case ERROR -> "Помилка"; case RUNNING -> "Виконується"; },
                    s.getCreatedCount(), s.getUpdatedCount(), s.getError()});
        }
        return ExcelSheets.write(new SheetData("Синхронізація", List.of(new Col("Джерело", 24), new Col("Початок", 17),
                new Col("Кінець", 17), new Col("Результат", 12), new Col("Нових", 9), new Col("Оновлено", 10), new Col("Помилка", 60)), rows));
    }
}
