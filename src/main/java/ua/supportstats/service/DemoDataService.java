package ua.supportstats.service;

import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.*;
import ua.supportstats.repo.AppUserRepository;
import ua.supportstats.repo.CategoryRepository;
import ua.supportstats.repo.InteractionRepository;

/** Тестові дані для перегляду інтерфейсу. Усі записи мають external_id з префіксом demo-. */
@Service
public class DemoDataService {
    static final List<String> MANAGERS = List.of("Олена Коваль", "Андрій Петренко", "Ірина Савчук", "Максим Демченко");
    static final List<String> CATEGORIES = List.of("Налаштування", "Помилка в програмі", "Оплата", "Навчання", "Інтеграції", "Інше");
    static final List<String> ORGS = List.of("Кафе «Ранок»", "Ресторан «Дніпро»", "Піцерія «Сонце»", "Бар «Лев»", "Кав'ярня «Зерно»",
            "Ресторан «Поділ»", "Бістро «Смак»");
    static final List<String> NAMES = List.of("Іван Мельник", "Оксана Бондар", "Петро Ткаченко", "Марія Кравець", "Юрій Шевчук", "");
    static final List<String> POSITIONS = List.of("Адміністратор", "Власник", "Бухгалтер", "Шеф-кухар", "Менеджер залу");
    static final List<String> QUESTIONS = List.of("Не друкує чек", "Як додати нову позицію в меню", "Питання щодо оплати тарифу",
            "Не синхронізується склад", "Потрібне навчання нового працівника", "Помилка при закритті зміни",
            "Як налаштувати знижки", "Не працює інтеграція з доставкою");

    private final InteractionRepository repo;
    private final CategoryRepository categories;
    private final AppUserRepository users;
    private final ZoneId zone;

    public DemoDataService(InteractionRepository repo, CategoryRepository categories, AppUserRepository users,
                           AppProperties props) {
        this.repo = repo;
        this.categories = categories;
        this.users = users;
        this.zone = props.timeZone();
    }

    public boolean hasDemo() {
        return repo.countByExternalIdStartingWith("demo-") > 0;
    }

    @Transactional
    public int clear() {
        return repo.deleteDemo();
    }

    @Transactional
    public int generate(int days) {
        repo.deleteDemo();
        Random rnd = new Random(42);
        List<AppUser> managerUsers = users.findAllByOrderByUsername().stream()
                .filter(u -> u.isEnabled() && u.getRole() == AppUser.Role.USER).toList();
        List<Category> cats = CATEGORIES.stream()
                .map(n -> categories.findByNameIgnoreCase(n).orElseGet(() -> categories.save(new Category(n)))).toList();
        ZonedDateTime now = ZonedDateTime.now(zone);
        List<Interaction> batch = new ArrayList<>();
        int n = 0;
        Random cbr = new Random(7); // передзвони після пропущених — окремо, щоб не зсувати решту демо-даних
        for (int d = 0; d < days; d++) {
            ZonedDateTime day = now.minusDays(d).toLocalDate().atTime(9, 0).atZone(zone);
            boolean weekend = day.getDayOfWeek().getValue() >= 6;
            int count = weekend ? 10 + rnd.nextInt(15) : 50 + rnd.nextInt(70);
            for (int k = 0; k < count; k++) {
                n++;
                ZonedDateTime ts = day.plusMinutes(rnd.nextInt(9 * 60));
                if (ts.isAfter(now)) continue;
                int roll = rnd.nextInt(100);
                boolean call = roll < 45;
                Source src = call ? Source.BINOTEL : roll < 60 ? Source.JIRA : roll < 75 ? Source.TELEGRAM
                        : roll < 85 ? Source.VIBER : roll < 92 ? Source.WHATSAPP : Source.OUTLOOK;
                Interaction it = new Interaction(src, "demo-" + n, ts.toInstant());
                if (managerUsers.isEmpty()) it.setManager(pick(rnd, MANAGERS)); // менеджерів ще немає — вигадані імена
                else it.setManagerUser(pick(rnd, managerUsers));
                it.setCustomerOrg(pick(rnd, ORGS));
                it.setCustomerName(pick(rnd, NAMES));
                it.setCustomerPosition(pick(rnd, POSITIONS));
                if (call) {
                    it.setChannel("Телефон (Binotel)");
                    it.setChatId(rnd.nextBoolean() ? "Основна лінія" : "Лінія підтримки");
                    it.setCustomerPhone("38067" + (1000000 + rnd.nextInt(9000000)));
                    boolean missed = rnd.nextInt(100) < 12;
                    it.setStatus(missed ? CallStatus.MISSED : CallStatus.ANSWERED);
                    it.setDurationSec(missed ? 0 : 30 + rnd.nextInt(870));
                    if (missed) addCallbacks(batch, it, cbr, managerUsers, now, "demo-" + n);
                    if (!missed && (d > 1 || rnd.nextInt(10) < 6)) {
                        it.setQuestion(pick(rnd, QUESTIONS));
                        it.setCategory(pick(rnd, cats));
                    }
                } else if (src != Source.JIRA) {
                    chat(it, src, rnd, ts);
                    it.setQuestion(pick(rnd, QUESTIONS));
                    if (rnd.nextInt(10) < 7) it.setCategory(pick(rnd, cats));
                    // частина розмов ще без відповіді співробітника
                    if (rnd.nextInt(100) < (d == 0 ? 25 : 6)) it.setManagerUser(null);
                } else {
                    it.setChannel("Jira Service Management");
                    it.setChatId(rnd.nextBoolean() ? "SD" : "SUP");
                    it.setStatus(pick(rnd, List.of("Відкрито", "В роботі", "Вирішено", "Вирішено")));
                    it.setQuestion(pick(rnd, QUESTIONS));
                    it.setCategory(pick(rnd, cats));
                }
                batch.add(it);
            }
        }
        repo.saveAll(batch);
        return batch.size();
    }

    /** Після пропущеного: частіше передзвонюють (інколи не з першої спроби), інколи ні. */
    private static void addCallbacks(List<Interaction> batch, Interaction missed, Random r, List<AppUser> managers,
                                     ZonedDateTime now, String id) {
        int roll = r.nextInt(100);
        if (roll < 15) return; // ще не передзвонювали
        int tries = roll < 70 ? 1 : 1 + r.nextInt(3);
        java.time.Instant at = missed.getCreatedAt();
        AppUser who = managers.isEmpty() ? null : managers.get(r.nextInt(managers.size()));
        for (int t = 1; t <= tries; t++) {
            at = at.plusSeconds(60L * (3 + r.nextInt(t == 1 ? 40 : 90)));
            if (at.isAfter(now.toInstant())) return;
            boolean last = t == tries;
            boolean reached = last && roll < 90;
            Interaction c = new Interaction(Source.BINOTEL, id + "-cb" + t, at);
            c.setChannel("Телефон (Binotel)");
            c.setChatId(missed.getChatId());
            c.setDirection(ua.supportstats.domain.Direction.OUT);
            c.setCustomerPhone(missed.getCustomerPhone());
            c.setCustomerOrg(missed.getCustomerOrg());
            c.setCustomerName(missed.getCustomerName());
            c.setCustomerPosition(missed.getCustomerPosition());
            if (who != null) c.setManagerUser(who); else c.setManager(pick(r, MANAGERS));
            c.setStatus(reached ? CallStatus.ANSWERED : CallStatus.MISSED);
            c.setDurationSec(reached ? 40 + r.nextInt(400) : 0);
            batch.add(c);
        }
    }

    static final List<String> TG_CHATS = List.of("Підтримка — Ресторан «Дніпро»", "Підтримка — Кафе «Ранок»", "Мережа «Смак» — техпідтримка",
            "Особисті повідомлення боту");
    static final List<String> MAILBOXES = List.of("support@company.ua", "help@company.ua");

    /** Розмова в месенджері або листування: назва чату, тривалість від першого до останнього повідомлення. */
    private static void chat(Interaction it, Source src, Random rnd, ZonedDateTime ts) {
        switch (src) {
            case TELEGRAM -> { it.setChannel("Telegram"); it.setChatId(pick(rnd, TG_CHATS)); }
            case VIBER -> { it.setChannel("Viber"); it.setChatId("Viber-бот підтримки"); }
            case WHATSAPP -> { it.setChannel("WhatsApp"); it.setChatId("+380 67 " + (100 + rnd.nextInt(900)) + " " + (10 + rnd.nextInt(90)) + " " + (10 + rnd.nextInt(90))); }
            default -> { it.setChannel("Пошта"); it.setChatId(pick(rnd, MAILBOXES)); }
        }
        it.setThreadKey("demo-" + src.name().toLowerCase() + "-" + it.getExternalId());
        int minutes = src == Source.OUTLOOK ? 20 + rnd.nextInt(600) : 3 + rnd.nextInt(rnd.nextInt(10) < 8 ? 40 : 240);
        it.setLastMessageAt(ts.plusMinutes(minutes).toInstant());
    }

    private static <T> T pick(Random rnd, List<T> list) {
        return list.get(rnd.nextInt(list.size()));
    }
}
