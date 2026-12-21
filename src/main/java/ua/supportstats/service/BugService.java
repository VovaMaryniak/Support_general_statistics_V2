package ua.supportstats.service;

import static ua.supportstats.service.ExcelSheets.norm;

import java.io.InputStream;
import java.time.Instant;
import java.time.ZoneId;
import java.util.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.Bug;
import ua.supportstats.domain.BugClient;
import ua.supportstats.domain.Interaction;
import ua.supportstats.repo.BugClientRepository;
import ua.supportstats.repo.BugRepository;
import ua.supportstats.repo.InteractionRepository;
import ua.supportstats.service.ExcelSheets.Col;
import ua.supportstats.service.ExcelSheets.Counter;
import ua.supportstats.service.ExcelSheets.Line;
import ua.supportstats.service.ExcelSheets.SheetData;

/**
 * Баги та фідбек клієнтам: фіксуємо клієнтів, які зверталися з багом, а після виправлення
 * повідомляємо їх і позначаємо, кому фідбек уже надано.
 */
@Service
public class BugService {
    /** Як можна повідомити клієнта. */
    public static final List<String> CHANNELS = List.of("Телефон", "Telegram", "Viber", "WhatsApp", "E-mail", "Jira");

    public record BugForm(String title, String description, String trackerUrl) {
    }

    public record ClientForm(String org, String name, String position, String phone, String contact, String channel,
                             Instant reportedAt, String note) {
    }

    /** Підсумки для карток угорі сторінки. */
    public record Summary(long active, long waitingClients, long pendingFeedback, long notified30) {
    }

    private final BugRepository repo;
    private final BugClientRepository clients;
    private final InteractionRepository interactions;
    private final ZoneId zone;

    public BugService(BugRepository repo, BugClientRepository clients, InteractionRepository interactions, AppProperties props) {
        this.repo = repo;
        this.clients = clients;
        this.interactions = interactions;
        this.zone = props.timeZone();
    }

    /** view: active — не виправлені; feedback — виправлені, де ще не всім повідомили; done — усім повідомлено; all. */
    @Transactional(readOnly = true)
    public List<Bug> list(String view, String q) {
        String query = norm(q);
        List<Bug> all = repo.findAllByOrderByUpdatedAtDescIdDesc();
        all.forEach(b -> b.getClients().size());
        return all.stream()
                .filter(b -> switch (view == null ? "" : view) {
                    case "active" -> b.isActive();
                    case "feedback" -> b.isNeedsFeedback();
                    case "done" -> !b.isActive() && !b.isNeedsFeedback();
                    default -> true;
                })
                .filter(b -> query.isEmpty() || norm(b.getTitle() + " " + b.getDescription() + " " + b.getTrackerUrl() + " "
                        + String.join(" ", b.getClients().stream().map(c -> c.getCustomerOrg() + " " + c.getCustomerName() + " "
                        + c.getPhone()).toList())).contains(query))
                // спершу ті, де треба дати фідбек, далі активні, потім закриті
                .sorted(Comparator.comparingInt((Bug b) -> b.isNeedsFeedback() ? 0 : b.isActive() ? 1 : 2))
                .toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Long> counts() {
        List<Bug> all = list("", "");
        return Map.of("active", all.stream().filter(Bug::isActive).count(),
                "feedback", all.stream().filter(Bug::isNeedsFeedback).count(),
                "done", all.stream().filter(b -> !b.isActive() && !b.isNeedsFeedback()).count(),
                "", (long) all.size());
    }

    @Transactional(readOnly = true)
    public Summary summary() {
        List<Bug> all = list("", "");
        Instant monthAgo = Instant.now().minusSeconds(30L * 24 * 3600);
        long active = all.stream().filter(Bug::isActive).count();
        long waiting = all.stream().filter(Bug::isActive).mapToLong(b -> b.getClients().size()).sum();
        long pending = all.stream().filter(b -> b.getStatus() == Bug.Status.FIXED).mapToLong(Bug::getPendingCount).sum();
        long notified = all.stream().flatMap(b -> b.getClients().stream())
                .filter(c -> c.isNotified() && c.getNotifiedAt() != null && c.getNotifiedAt().isAfter(monthAgo)).count();
        return new Summary(active, waiting, pending, notified);
    }

    public long pendingFeedback() {
        return repo.countPendingFeedback();
    }

    @Transactional(readOnly = true)
    public Bug get(long id) {
        Bug b = repo.findById(id).orElseThrow(() -> new IllegalArgumentException("Баг не знайдено"));
        b.getClients().forEach(c -> { if (c.getInteraction() != null) c.getInteraction().getId(); });
        return b;
    }

    /** Баги, до яких можна додати клієнта (ще не виправлені — спершу; виправлені теж можна). */
    @Transactional(readOnly = true)
    public List<Bug> forLinking() {
        return repo.findAllByOrderByUpdatedAtDescIdDesc().stream()
                .sorted(Comparator.comparing((Bug b) -> !b.isActive()).thenComparing(Bug::getTitle, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    @Transactional
    public Bug create(BugForm f, AppUser author) {
        Bug b = new Bug(author);
        apply(b, f);
        return repo.save(b);
    }

    @Transactional
    public Bug update(long id, BugForm f) {
        Bug b = get(id);
        apply(b, f);
        return b;
    }

    @Transactional
    public Bug status(long id, Bug.Status status, String fixNote) {
        Bug b = get(id);
        String note = fixNote == null ? null : fixNote.strip();
        if (note != null && note.length() > 2000) throw new IllegalArgumentException("Опис виправлення задовгий (до 2000 символів)");
        b.setStatus(status, note);
        return b;
    }

    @Transactional
    public Bug delete(long id) {
        Bug b = get(id);
        repo.delete(b);
        return b;
    }

    private static void apply(Bug b, BugForm f) {
        String title = clean(f.title());
        if (title.isEmpty()) throw new IllegalArgumentException("Опишіть баг коротко в назві");
        if (title.length() > 300) throw new IllegalArgumentException("Назва задовга (до 300 символів)");
        String desc = f.description() == null ? "" : f.description().strip();
        if (desc.length() > 4000) throw new IllegalArgumentException("Опис задовгий (до 4000 символів)");
        String url = f.trackerUrl() == null || f.trackerUrl().isBlank() ? "" : InstructionService.url(f.trackerUrl());
        b.update(title, desc, url);
    }

    // ------------------------------------------------------------ клієнти

    @Transactional
    public BugClient addClient(long bugId, ClientForm f, AppUser by) {
        Bug b = get(bugId);
        String org = clean(f.org()), name = clean(f.name());
        String phone = f.phone() == null || f.phone().isBlank() ? "" : Phones.normalize(f.phone());
        if (org.isEmpty() && name.isEmpty() && phone.isEmpty())
            throw new IllegalArgumentException("Вкажіть заклад, ПІБ або телефон клієнта");
        boolean dup = b.getClients().stream().anyMatch(c -> norm(c.getCustomerOrg()).equals(norm(org))
                && norm(c.getCustomerName()).equals(norm(name)) && c.getPhone().equals(phone));
        if (dup) throw new IllegalArgumentException("Цей клієнт уже є у списку бага");
        BugClient c = new BugClient(b, by);
        c.setDetails(org, name, limit(clean(f.position()), 200), phone, limit(clean(f.contact()), 300), limit(clean(f.channel()), 60),
                f.reportedAt(), limit(f.note() == null ? "" : f.note().strip(), 1000));
        b.getClients().add(c);
        return clients.save(c);
    }

    /** Додати клієнта зі звернення (картка дзвінка/чату): дані клієнта беруться зі звернення. */
    @Transactional
    public BugClient addFromInteraction(long bugId, long interactionId, AppUser by) {
        Interaction it = interactions.findById(interactionId).orElseThrow(() -> new IllegalArgumentException("Звернення не знайдено"));
        if (clients.existsByBugIdAndInteractionId(bugId, interactionId))
            throw new IllegalArgumentException("Це звернення вже прив'язане до бага");
        Bug b = get(bugId);
        BugClient c = new BugClient(b, by);
        String contact = switch (it.getSource()) {
            case OUTLOOK, TELEGRAM, VIBER -> it.getChatId();
            default -> "";
        };
        c.setDetails(it.getCustomerOrg(), it.getCustomerName(), it.getCustomerPosition(), it.getCustomerPhone(), contact,
                it.getSource().getLabel(), it.getCreatedAt(), it.getQuestion());
        c.setInteraction(it);
        b.getClients().add(c);
        return clients.save(c);
    }

    @Transactional(readOnly = true)
    public List<BugClient> ofInteraction(long interactionId) {
        List<BugClient> list = clients.findByInteractionId(interactionId);
        list.forEach(c -> c.getBug().getClients().size());
        return list;
    }

    @Transactional
    public BugClient notified(long clientId, boolean done, String via, AppUser by) {
        BugClient c = client(clientId);
        if (done) c.markNotified(by, CHANNELS.contains(via) ? via : "");
        else c.unmarkNotified();
        return c;
    }

    /** Позначити всіх ще не повідомлених клієнтів бага. */
    @Transactional
    public int notifyAll(long bugId, String via, AppUser by) {
        int n = 0;
        for (BugClient c : get(bugId).getClients()) {
            if (!c.isNotified()) {
                c.markNotified(by, CHANNELS.contains(via) ? via : "");
                n++;
            }
        }
        return n;
    }

    /** Прибрати клієнта: керівник відділу або той, хто додав. */
    @Transactional
    public BugClient removeClient(long clientId, AppUser me, boolean admin) {
        BugClient c = client(clientId);
        if (!admin && !c.isAddedBy(me)) throw new IllegalArgumentException("Прибрати клієнта може керівник відділу або той, хто його додав");
        c.getBug().getClients().remove(c);
        clients.delete(c);
        return c;
    }

    private BugClient client(long id) {
        BugClient c = clients.findById(id).orElseThrow(() -> new IllegalArgumentException("Клієнта не знайдено"));
        c.getBug().getTitle();
        return c;
    }

    /** Текст повідомлення клієнту про виправлення — копіюється однією кнопкою. */
    public static String message(Bug b, BugClient c) {
        StringBuilder sb = new StringBuilder("Добрий день");
        if (c != null && !c.getGreetingName().isBlank()) sb.append(", ").append(c.getGreetingName());
        sb.append("! Ви зверталися до технічної підтримки МІС щодо проблеми «").append(b.getTitle()).append("». ")
                .append("Повідомляємо, що її виправлено");
        if (!b.getFixNote().isBlank()) sb.append(": ").append(b.getFixNote().strip().replaceAll("[.\\s]+$", ""));
        sb.append(". Дякуємо за звернення! Якщо проблема повториться — напишіть або зателефонуйте нам.");
        return sb.toString();
    }

    private static String clean(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").strip();
    }

    private static String limit(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    // ================================================================ Excel

    private static final Map<String, List<String>> COLS = Map.of(
            "bug", List.of("Баг", "Назва бага", "Проблема", "Помилка"),
            "org", List.of("Заклад", "Організація", "Клієнт"),
            "name", List.of("ПІБ", "ПІБ клієнта", "Контактна особа"),
            "position", List.of("Посада"),
            "phone", List.of("Телефон", "Номер телефону"),
            "contact", List.of("Контакт", "Куди повідомити", "E-mail", "Email"),
            "channel", List.of("Канал звернення", "Канал", "Джерело"),
            "date", List.of("Дата звернення", "Дата"),
            "notified", List.of("Фідбек надано", "Повідомлено", "Фідбек"),
            "via", List.of("Як повідомили"));

    @Transactional(readOnly = true)
    public byte[] export(String view, String q) throws Exception {
        List<Object[]> bugs = new ArrayList<>();
        List<Object[]> rows = new ArrayList<>();
        for (Bug b : list(view, q)) {
            bugs.add(new Object[]{b.getTitle(), b.getStatus().getLabel(), b.getClients().size(), b.getNotifiedCount(),
                    b.getPendingCount(), b.getFixNote(), b.getFixedAt() == null ? null : b.getFixedAt().atZone(zone).toLocalDateTime(),
                    b.getTrackerUrl(), b.getCreatedByLabel(), b.getCreatedAt().atZone(zone).toLocalDateTime()});
            for (BugClient c : b.getClients()) {
                rows.add(new Object[]{b.getTitle(), b.getStatus().getLabel(), c.getCustomerOrg(), c.getCustomerName(),
                        c.getCustomerPosition(), c.getPhone().isBlank() ? "" : Phones.pretty(c.getPhone()), c.getContact(),
                        c.getChannel(), c.getReportedAt().atZone(zone).toLocalDateTime(), c.isNotified() ? "Так" : "Ні",
                        c.getNotifiedAt() == null ? null : c.getNotifiedAt().atZone(zone).toLocalDateTime(),
                        c.getNotifiedByLabel(), c.getNotifiedVia(), c.getNote(), c.getAddedByLabel()});
            }
        }
        return ExcelSheets.write(
                new SheetData("Клієнти з багами", List.of(new Col("Баг", 40), new Col("Статус бага", 14), new Col("Заклад", 30),
                        new Col("ПІБ", 24), new Col("Посада", 20), new Col("Телефон", 18), new Col("Контакт", 24),
                        new Col("Канал звернення", 18), new Col("Дата звернення", 17), new Col("Фідбек надано", 13),
                        new Col("Коли повідомили", 17), new Col("Хто повідомив", 22), new Col("Як повідомили", 14),
                        new Col("Примітка", 40), new Col("Додав", 22)), rows),
                new SheetData("Баги", List.of(new Col("Баг", 40), new Col("Статус", 14), new Col("Клієнтів", 10),
                        new Col("Повідомлено", 12), new Col("Чекають фідбеку", 15), new Col("Що виправлено", 40),
                        new Col("Дата виправлення", 17), new Col("Посилання на задачу", 40), new Col("Створив", 22),
                        new Col("Створено", 17)), bugs));
    }

    /** Імпорт клієнтів: бага немає — створюється; той самий клієнт двічі не додається; «Фідбек надано: так» — позначає. */
    @Transactional
    public ExcelSheets.Report importFile(InputStream in, AppUser by) throws Exception {
        Counter c = new Counter();
        for (Line l : ExcelSheets.read(in, COLS, Set.of("bug"))) {
            try {
                String title = clean(l.text("bug"));
                if (title.isEmpty()) throw new IllegalArgumentException("порожня назва бага");
                Bug b = repo.findFirstByTitleIgnoreCase(title).orElse(null);
                if (b == null) b = create(new BugForm(title, "", ""), by);
                String org = l.has("org") ? l.text("org") : "", name = l.has("name") ? l.text("name") : "";
                String phone = l.has("phone") ? l.text("phone") : "";
                if (org.isBlank() && name.isBlank() && phone.isBlank()) {
                    c.created(); // лише баг без клієнтів
                    continue;
                }
                String nphone = phone.isBlank() ? "" : Phones.normalize(phone);
                BugClient existing = b.getClients().stream().filter(x -> norm(x.getCustomerOrg()).equals(norm(clean(org)))
                        && norm(x.getCustomerName()).equals(norm(clean(name))) && x.getPhone().equals(nphone)).findFirst().orElse(null);
                boolean notified = l.has("notified") && l.yes("notified", false);
                if (existing != null) {
                    if (notified && !existing.isNotified()) {
                        existing.markNotified(by, l.has("via") ? l.text("via") : "");
                        c.updated();
                    } else {
                        c.same();
                    }
                    continue;
                }
                Instant at = l.has("date") && l.date("date") != null ? l.date("date").atStartOfDay(zone).toInstant() : null;
                BugClient nc = addClient(b.getId(), new ClientForm(org, name, l.has("position") ? l.text("position") : "", phone,
                        l.has("contact") ? l.text("contact") : "", l.has("channel") ? l.text("channel") : "", at, ""), by);
                if (notified) nc.markNotified(by, l.has("via") ? l.text("via") : "");
                c.created();
            } catch (IllegalArgumentException e) {
                c.error(l, e.getMessage());
            }
        }
        return c.report();
    }
}
