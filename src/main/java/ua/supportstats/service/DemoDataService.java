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
        List<String> managers = managers();
        List<Category> cats = CATEGORIES.stream()
                .map(n -> categories.findByNameIgnoreCase(n).orElseGet(() -> categories.save(new Category(n)))).toList();
        ZonedDateTime now = ZonedDateTime.now(zone);
        List<Interaction> batch = new ArrayList<>();
        int n = 0;
        for (int d = 0; d < days; d++) {
            ZonedDateTime day = now.minusDays(d).toLocalDate().atTime(9, 0).atZone(zone);
            boolean weekend = day.getDayOfWeek().getValue() >= 6;
            int count = weekend ? 10 + rnd.nextInt(15) : 50 + rnd.nextInt(70);
            for (int k = 0; k < count; k++) {
                n++;
                ZonedDateTime ts = day.plusMinutes(rnd.nextInt(9 * 60));
                if (ts.isAfter(now)) continue;
                boolean call = rnd.nextInt(100) < 65;
                Interaction it = new Interaction(call ? Source.BINOTEL : Source.JIRA, "demo-" + n, ts.toInstant());
                it.setManager(pick(rnd, managers));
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
                    if (!missed && (d > 1 || rnd.nextInt(10) < 6)) {
                        it.setQuestion(pick(rnd, QUESTIONS));
                        it.setCategory(pick(rnd, cats));
                    }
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

    /** Менеджери для тестових даних: активні користувачі з роллю «Менеджер технічної підтримки», інакше — вигадані імена. */
    List<String> managers() {
        List<String> names = users.findAllByOrderByUsername().stream()
                .filter(u -> u.isEnabled() && u.getRole() == AppUser.Role.USER)
                .map(AppUser::getDisplayName).toList();
        return names.isEmpty() ? MANAGERS : names;
    }

    private static <T> T pick(Random rnd, List<T> list) {
        return list.get(rnd.nextInt(list.size()));
    }
}
