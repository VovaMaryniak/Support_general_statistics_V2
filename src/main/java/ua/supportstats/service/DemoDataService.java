package ua.supportstats.service;

import java.time.*;
import java.util.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.*;
import ua.supportstats.repo.AppUserRepository;
import ua.supportstats.repo.CategoryRepository;
import ua.supportstats.repo.DirectionMemberRepository;
import ua.supportstats.repo.InteractionRepository;

/**
 * Тестові дані технічної підтримки медичної інформаційної системи (МІС) для перегляду інтерфейсу:
 * дзвінки Binotel (з пропущеними й передзвонами), Jira SM, Telegram, Viber, WhatsApp, Outlook та Excel.
 * Усі записи мають external_id з префіксом demo-, тож їх можна прибрати одним кліком.
 */
@Service
public class DemoDataService {
    /** Версія набору тестових даних: якщо в базі старіша — при старті вони перегенеровуються самі. */
    public static final String VERSION = "mis-3";
    static final String STATE_KEY = "demo_version";
    /** Категорії, які створювала попередня версія тестових даних (не стосуються МІС). */
    static final List<String> LEGACY_CATEGORIES = List.of("Налаштування", "Оплата", "Навчання", "Інтеграції");

    static final List<String> MANAGERS = List.of("Олена Коваль", "Андрій Петренко", "Ірина Савчук", "Максим Демченко");

    /** Категорії за замовчуванням (якщо в системі ще немає своїх). */
    static final List<String> CATEGORIES = List.of("Правила внесення ЕМЗ", "Незнання системи", "Питання технічних налаштувань",
            "Помилка в програмі", "КЕП та підпис", "Інтеграція з ЕСОЗ", "Інше");

    /** Типове звернення: питання, категорія, що зроблено, і як клієнт це написав. */
    record Case(String question, String category, String comment, String message) {
    }

    static final List<Case> CASES = List.of(
            new Case("Не вдається підписати декларацію КЕП", "КЕП та підпис",
                    "Ключ прострочений — підказали, як перевипустити в АЦСК, після цього підпис пройшов",
                    "Добрий день! Лікар не може підписати декларацію, пише «помилка перевірки сертифіката». Що робити?"),
            new Case("Помилка ЕСОЗ при створенні електронного направлення", "Інтеграція з ЕСОЗ",
                    "Не був заповнений код послуги за НК 026. Показали, де вказати, направлення створено",
                    "При створенні направлення на МРТ вискакує помилка від ЕСОЗ, направлення не зберігається."),
            new Case("Як виписати е-рецепт за програмою «Доступні ліки»", "Незнання системи",
                    "Провели коротке навчання, надіслали інструкцію з МІС",
                    "Підкажіть, будь ласка, як виписати рецепт на інсулін за програмою реімбурсації?"),
            new Case("Пацієнт не отримує SMS з кодом для декларації", "Інтеграція з ЕСОЗ",
                    "Номер пацієнта не верифікований в ЕСОЗ — оформили декларацію з документами, без SMS",
                    "Пацієнтка не отримує SMS з кодом, декларацію підписати не можемо, вона чекає в кабінеті."),
            new Case("Як оформити медичний висновок про тимчасову непрацездатність", "Правила внесення ЕМЗ",
                    "Пояснили порядок: взаємодія → епізод → висновок; надіслали інструкцію",
                    "Як правильно відкрити е-лікарняний, якщо пацієнт уже має відкритий епізод?"),
            new Case("Помилка 422 при відправці епізоду в ЕСОЗ", "Помилка в програмі",
                    "Відтворили помилку, передали розробникам (SUP), дали тимчасовий обхід",
                    "Епізод не відправляється в ЕСОЗ, код помилки 422. Скрін додаю."),
            new Case("Заблоковано обліковий запис лікаря", "Питання технічних налаштувань",
                    "Розблокували запис, скинули пароль, лікар увійшов",
                    "Лікар тричі ввів неправильний пароль, тепер не може увійти в систему."),
            new Case("Як додати нового лікаря і прив'язати до підрозділу", "Незнання системи",
                    "Показали, як створити працівника, посаду та прив'язку до підрозділу, і подати в ЕСОЗ",
                    "До нас прийшов новий педіатр. Як його додати в МІС, щоб міг укладати декларації?"),
            new Case("Не друкується інформаційна довідка декларації", "Питання технічних налаштувань",
                    "Збився принтер за замовчуванням у браузері — налаштували друк",
                    "Після підписання декларації не друкується довідка для пацієнта, кнопка не реагує."),
            new Case("Розклад лікаря не відображається в онлайн-записі", "Питання технічних налаштувань",
                    "Не був опублікований графік прийому — увімкнули публікацію",
                    "Пацієнти скаржаться, що не можуть записатися онлайн до терапевта, розкладу не видно."),
            new Case("Помилка завантаження файлового ключа КЕП", "КЕП та підпис",
                    "Ключ у форматі .jks — показали, як обрати правильний сертифікат, підпис працює",
                    "Не завантажується файловий ключ, пише «невірний пароль», хоча пароль правильний."),
            new Case("Як скасувати помилково створене направлення", "Правила внесення ЕМЗ",
                    "Пояснили, що направлення відкликається через «Відкликати» з причиною, а не видаляється",
                    "Медсестра створила направлення не тому пацієнту. Як його видалити?"),
            new Case("Як внести щеплення в ЕСОЗ", "Правила внесення ЕМЗ",
                    "Показали, як внести імунізацію в рамках взаємодії, надіслали інструкцію",
                    "Як правильно внести вакцинацію від кору, щоб вона потрапила в ЕСОЗ?"),
            new Case("Не підтягуються результати лабораторних досліджень", "Інтеграція з ЕСОЗ",
                    "Лабораторія не відправила звіт у ЕСОЗ — порадили звернутися в лабораторію",
                    "Результати аналізів пацієнта є в лабораторії, але в МІС їх не видно вже другий день."),
            new Case("Як сформувати звіт для НСЗУ за пакетами", "Незнання системи",
                    "Показали звіт «Пакети НСЗУ» та фільтри за періодом",
                    "Головний лікар просить звіт за пакетами медичних гарантій за квартал. Де його взяти?"),
            new Case("Помилка у довіднику МКХ-10 / ICPC-2", "Помилка в програмі",
                    "Довідник оновлено, попросили перезайти в систему",
                    "Не знаходить код діагнозу J06.9 при пошуку, хоча раніше знаходило."),
            new Case("Потрібне навчання для нової медсестри", "Незнання системи",
                    "Призначили онлайн-навчання на завтра 10:00",
                    "У нас нова медична сестра, можна організувати навчання роботі в МІС?"),
            new Case("Зміна даних закладу в ЕСОЗ (нова ліцензія)", "Питання технічних налаштувань",
                    "Пояснили порядок оновлення ліцензії і повторного підписання даних закладу",
                    "Отримали нову ліцензію МОЗ. Як оновити дані закладу в ЕСОЗ?"),
            new Case("Не відкривається електронна медична картка пацієнта", "Помилка в програмі",
                    "Очистили кеш браузера, картка відкривається",
                    "При відкритті картки пацієнта довго крутиться завантаження і нічого не відкривається."),
            new Case("Як створити медичний висновок про народження", "Правила внесення ЕМЗ",
                    "Показали послідовність дій та обов'язкові поля, надіслали інструкцію",
                    "Пологовий: як оформити медичний висновок про народження в системі?"));

    static final List<String> ORGS = List.of("КНП «Центр ПМСД №1» Подільського району", "КНП «Міська лікарня №5»",
            "Амбулаторія ЗПСМ с. Петрівка", "ФОП Коваленко О. В. (сімейний лікар)", "Медичний центр «Здоров'я+»",
            "КНП «ЦПМСД №3» Шевченківського району", "КНП «Пологовий будинок №2»", "Стоматологічна клініка «Усмішка»",
            "Лабораторія «МедТест»", "КНП «Обласна дитяча лікарня»", "КНП «Центральна районна лікарня»",
            "Медичний центр «Сімейний лікар»");
    static final List<String> FIRST = List.of("Іван", "Оксана", "Петро", "Марія", "Юрій", "Наталія", "Олег", "Тетяна", "Василь",
            "Світлана", "Андрій", "Людмила", "Сергій", "Ганна", "Микола", "Ірина", "Віктор", "Олена");
    static final List<String> LAST = List.of("Мельник", "Бондар", "Ткаченко", "Кравець", "Шевчук", "Коваленко", "Лисенко",
            "Гнатюк", "Савченко", "Руденко", "Мороз", "Поліщук", "Олійник", "Марченко");
    static final List<String> POSITIONS = List.of("Сімейний лікар", "Лікар-педіатр", "Лікар-терапевт", "Медична сестра",
            "Медична сестра", "Реєстратор", "Реєстратор", "Головний лікар", "Заступник з медичної частини", "Адміністратор МІС");

    static final List<String> LINES = List.of("Лінія підтримки МІС", "Лінія ЕСОЗ та КЕП");
    static final List<String> MAILBOXES = List.of("support@mis-demo.ua", "esoz@mis-demo.ua");
    static final List<String> JIRA_PROJECTS = List.of("SD", "MIS");

    /** Клієнт: один і той самий лікар звертається кількома каналами, тож видно історію звернень. */
    record Client(String org, String name, String position, String phone) {
    }

    private final InteractionRepository repo;
    private final CategoryRepository categories;
    private final AppUserRepository users;
    private final DirectionMemberRepository directionMembers;
    private final ZoneId zone;
    private final IntegrationState state;
    private final ua.supportstats.repo.BugRepository bugs;
    private DirectoryService directory;

    @org.springframework.beans.factory.annotation.Autowired
    void setDirectory(DirectoryService directory) {
        this.directory = directory;
    }

    public DemoDataService(InteractionRepository repo, CategoryRepository categories, AppUserRepository users,
                           DirectionMemberRepository directionMembers, IntegrationState state,
                           ua.supportstats.repo.BugRepository bugs, AppProperties props) {
        this.state = state;
        this.bugs = bugs;
        this.repo = repo;
        this.categories = categories;
        this.users = users;
        this.directionMembers = directionMembers;
        this.zone = props.timeZone();
    }

    public boolean hasDemo() {
        return repo.countByExternalIdStartingWith("demo-") > 0;
    }

    /** Тестові дані є, але створені старішою версією генератора. */
    public boolean isOutdated() {
        return hasDemo() && !VERSION.equals(state.get(STATE_KEY).orElse(""));
    }

    /** Оновлює застарілі тестові дані й прибирає категорії старого набору, якими ніхто не користується. */
    @Transactional
    public int upgrade() {
        int n = generate(60);
        for (String name : LEGACY_CATEGORIES) {
            categories.findByNameIgnoreCase(name).ifPresent(c -> {
                if (repo.countByCategoryId(c.getId()) == 0) categories.delete(c);
            });
        }
        return n;
    }

    @Transactional
    public int clear() {
        bugs.deleteDemo();
        return repo.deleteDemo();
    }

    @Transactional
    public int generate(int days) {
        bugs.deleteDemo();
        repo.deleteDemo();
        Random rnd = new Random(42);
        List<AppUser> managerUsers = users.findAllByOrderByUsername().stream()
                .filter(u -> u.isEnabled() && u.getRole() == AppUser.Role.USER).toList();
        Map<Source, List<AppUser>> responsible = new EnumMap<>(Source.class);
        for (Source s : DirectionService.DIRECTIONS) {
            List<AppUser> m = directionMembers.findBySourceOrderByPositionAscIdAsc(s).stream()
                    .map(DirectionMember::getUser).filter(AppUser::isEnabled).toList();
            if (!m.isEmpty()) responsible.put(s, m);
        }
        Map<String, Category> cats = categories();
        List<Client> clients = clients(rnd);

        ZonedDateTime now = ZonedDateTime.now(zone);
        List<Interaction> batch = new ArrayList<>();
        int n = 0;
        Random cbr = new Random(7); // передзвони після пропущених
        for (int d = 0; d < days; d++) {
            ZonedDateTime day = now.minusDays(d).toLocalDate().atTime(8, 0).atZone(zone);
            boolean weekend = day.getDayOfWeek().getValue() >= 6;
            int count = weekend ? 8 + rnd.nextInt(12) : 55 + rnd.nextInt(60);
            for (int k = 0; k < count; k++) {
                n++;
                // пік звернень — початок прийому (8–12), далі спад
                int minute = rnd.nextInt(10) < 6 ? rnd.nextInt(4 * 60) : rnd.nextInt(10 * 60);
                ZonedDateTime ts = day.plusMinutes(minute);
                if (ts.isAfter(now)) continue;
                int roll = rnd.nextInt(100);
                Source src = roll < 42 ? Source.BINOTEL : roll < 56 ? Source.JIRA : roll < 70 ? Source.TELEGRAM
                        : roll < 80 ? Source.VIBER : roll < 88 ? Source.WHATSAPP : roll < 97 ? Source.OUTLOOK : Source.EXCEL;
                if (src == Source.EXCEL && d < 14) src = Source.BINOTEL; // імпорт з Excel — старіша історія
                Client cl = pick(rnd, clients);
                Case cs = pick(rnd, CASES);
                Interaction it = new Interaction(src, "demo-" + n, ts.toInstant());
                List<AppUser> pool = responsible.getOrDefault(src, managerUsers);
                if (pool.isEmpty()) it.setManager(pick(rnd, MANAGERS)); // менеджерів ще немає — вигадані імена
                else it.setManagerUser(pick(rnd, pool));
                it.setCustomerOrg(cl.org());
                it.setCustomerName(cl.name());
                it.setCustomerPosition(cl.position());
                Category category = cats.get(cs.category());
                switch (src) {
                    case BINOTEL -> {
                        it.setChannel("Телефон (Binotel)");
                        it.setChatId(cs.category().equals("КЕП та підпис") || cs.category().equals("Інтеграція з ЕСОЗ")
                                ? LINES.get(1) : LINES.get(0));
                        it.setCustomerPhone(cl.phone());
                        boolean missed = rnd.nextInt(100) < (minute < 120 ? 18 : 9); // зранку пропускають частіше
                        it.setStatus(missed ? CallStatus.MISSED : CallStatus.ANSWERED);
                        it.setDurationSec(missed ? 0 : 40 + rnd.nextInt(rnd.nextInt(10) < 8 ? 420 : 1500));
                        if (missed) addCallbacks(batch, it, cbr, managerUsers, now, "demo-" + n);
                        else if (d > 1 || rnd.nextInt(10) < 6) { // свіжі дзвінки частково ще без картки
                            it.setQuestion(cs.question());
                            it.setCategory(category);
                            if (rnd.nextInt(10) < 8) it.setComment(cs.comment());
                        }
                    }
                    case EXCEL -> {
                        it.setChannel("Телефон (Excel)");
                        it.setCustomerPhone(cl.phone());
                        it.setQuestion(cs.question());
                        it.setCategory(category);
                        it.setComment(cs.comment());
                    }
                    case JIRA -> {
                        String project = pick(rnd, JIRA_PROJECTS);
                        it.setChannel("Jira Service Management");
                        it.setChatId(project);
                        it.setStatus(d == 0 ? pick(rnd, List.of("Відкрито", "В роботі", "Очікує клієнта"))
                                : pick(rnd, List.of("В роботі", "Очікує клієнта", "Вирішено", "Вирішено", "Вирішено", "Закрито")));
                        it.setQuestion(cs.question());
                        it.setCategory(category);
                        it.setRawText(cs.message() + "\n\n" + cl.name() + ", " + cl.position().toLowerCase() + "\n" + cl.org());
                        if (!it.getStatus().equals("Відкрито")) it.setComment(cs.comment());
                        // останнє оновлення заявки — для середньої тривалості
                        ZonedDateTime upd = ts.plusMinutes(15 + rnd.nextInt(rnd.nextInt(10) < 7 ? 240 : 2880));
                        it.setLastMessageAt((upd.isAfter(now) ? now : upd).toInstant());
                    }
                    default -> {
                        chat(it, src, rnd, ts, cl);
                        it.setQuestion(cs.question());
                        it.setRawText(cs.message());
                        if (rnd.nextInt(10) < 8) it.setCategory(category);
                        // частина розмов ще без відповіді співробітника
                        if (rnd.nextInt(100) < (d == 0 ? 25 : 5)) {
                            it.setManagerUser(null);
                            it.setManager("");
                        } else if (rnd.nextInt(10) < 7) {
                            it.setComment(cs.comment());
                        }
                    }
                }
                batch.add(it);
            }
        }
        repo.saveAll(batch);
        demoBugs(batch, managerUsers, now);
        if (directory != null) { // довідники «Категорія користувача» і «Заклад» — зі згенерованих звернень
            directory.fillFromInteractions(DirectoryItem.Kind.POSITION);
            directory.fillFromInteractions(DirectoryItem.Kind.ORG);
        }
        state.put(STATE_KEY, VERSION);
        return batch.size();
    }

    /** Тестові баги для сторінки «Баги та фідбек»: клієнти — із демо-звернень з таким самим питанням. */
    private void demoBugs(List<Interaction> batch, List<AppUser> managers, ZonedDateTime now) {
        record Demo(String question, Bug.Status status, int fixedDaysAgo, int notified, String fixNote, String tracker) {
        }
        List<Demo> list = List.of(
                new Demo("Помилка 422 при відправці епізоду в ЕСОЗ", Bug.Status.FIXED, 1, 2,
                        "у версії МІС 3.14 епізоди знову відправляються в ЕСОЗ без помилки", "https://jira.example.ua/browse/MIS-1423"),
                new Demo("Помилка у довіднику МКХ-10 / ICPC-2", Bug.Status.FIXED, 9, 99,
                        "довідник діагнозів оновлено, пошук за кодом працює", "https://jira.example.ua/browse/MIS-1398"),
                new Demo("Не відкривається електронна медична картка пацієнта", Bug.Status.IN_PROGRESS, 0, 0, "",
                        "https://jira.example.ua/browse/MIS-1440"),
                new Demo("Не друкується інформаційна довідка декларації", Bug.Status.OPEN, 0, 0, "", ""));
        Random r = new Random(11);
        AppUser author = managers.isEmpty() ? null : managers.get(0);
        for (Demo d : list) {
            List<Interaction> from = batch.stream().filter(i -> d.question().equals(i.getQuestion()) && i.getDirection() != Direction.OUT)
                    .sorted(java.util.Comparator.comparing(Interaction::getCreatedAt).reversed()).limit(7).toList();
            Bug b = new Bug(author);
            b.update(d.question(), "Тестовий баг: клієнти зверталися з цією проблемою різними каналами.", d.tracker());
            b.setDemo(true);
            b.setStatus(d.status(), d.fixNote());
            if (d.status() == Bug.Status.FIXED) b.setFixedAt(now.minusDays(d.fixedDaysAgo()).toInstant());
            if (!from.isEmpty()) b.setCreatedAt(from.get(from.size() - 1).getCreatedAt());
            int k = 0;
            for (Interaction it : from) {
                BugClient c = new BugClient(b, managers.isEmpty() ? null : managers.get(r.nextInt(managers.size())));
                c.setDetails(it.getCustomerOrg(), it.getCustomerName(), it.getCustomerPosition(), it.getCustomerPhone(),
                        it.getSource() == Source.OUTLOOK || it.getSource() == Source.TELEGRAM ? it.getChatId() : "",
                        it.getSource().getLabel(), it.getCreatedAt(), "");
                c.setInteraction(it);
                if (k++ < d.notified()) {
                    c.markNotified(managers.isEmpty() ? null : managers.get(r.nextInt(managers.size())),
                            pick(r, List.of("Телефон", "Telegram", "Viber", "E-mail")));
                    c.setNotifiedAt(b.getFixedAt().plusSeconds(3600L * (1 + r.nextInt(20))));
                } else if (d.status() == Bug.Status.FIXED && k == d.notified() + 1) { // не додзвонились двічі
                    AppUser m = managers.isEmpty() ? null : managers.get(r.nextInt(managers.size()));
                    c.markNoAnswer(m, "Телефон", "");
                    c.markNoAnswer(m, "Телефон", "Не бере слухавку, передзвонити після 14:00");
                    c.setLastAttemptAt(b.getFixedAt().plusSeconds(3600L * 3));
                } else if (d.status() == Bug.Status.FIXED && k == d.notified() + 2) { // написали, чекаємо відповіді
                    c.markWaiting(managers.isEmpty() ? null : managers.get(r.nextInt(managers.size())), "Viber",
                            "Надіслали повідомлення, чекаємо підтвердження");
                    c.setLastAttemptAt(b.getFixedAt().plusSeconds(3600L * 5));
                }
                b.getClients().add(c);
            }
            bugs.save(b);
        }
    }

    /** Категорії: беремо наявні в системі з такими назвами; якщо своїх категорій мало — створюємо типові. */
    private Map<String, Category> categories() {
        List<Category> active = categories.findByActiveTrueOrderByName();
        Map<String, Category> res = new HashMap<>();
        boolean create = active.size() < 3;
        List<Category> fallback = new ArrayList<>();
        for (String name : CATEGORIES) {
            Optional<Category> found = categories.findByNameIgnoreCase(name);
            if (found.isPresent()) res.put(name, found.get());
            else if (create) res.put(name, categories.save(new Category(name)));
        }
        for (Category c : active) if (!res.containsValue(c)) fallback.add(c);
        // немає категорії з такою назвою — підставляємо одну з наявних
        int i = 0;
        for (String name : CATEGORIES) {
            if (!res.containsKey(name)) {
                res.put(name, fallback.isEmpty() ? null : fallback.get(i++ % fallback.size()));
            }
        }
        return res;
    }

    private static List<Client> clients(Random rnd) {
        List<Client> res = new ArrayList<>();
        for (int i = 0; i < 48; i++) {
            String name = pick(rnd, LAST) + " " + pick(rnd, FIRST);
            res.add(new Client(ORGS.get(i % ORGS.size()), rnd.nextInt(12) == 0 ? "" : name, pick(rnd, POSITIONS),
                    "380" + pick(rnd, List.of("67", "50", "63", "97", "93", "66")) + (1000000 + rnd.nextInt(9000000))));
        }
        return res;
    }

    /** Після пропущеного: частіше передзвонюють (інколи не з першої спроби), інколи ні. */
    private static void addCallbacks(List<Interaction> batch, Interaction missed, Random r, List<AppUser> managers,
                                     ZonedDateTime now, String id) {
        int roll = r.nextInt(100);
        if (roll < 15) return; // ще не передзвонювали
        int tries = roll < 70 ? 1 : 1 + r.nextInt(3);
        Instant at = missed.getCreatedAt();
        AppUser who = managers.isEmpty() ? null : managers.get(r.nextInt(managers.size()));
        for (int t = 1; t <= tries; t++) {
            at = at.plusSeconds(60L * (3 + r.nextInt(t == 1 ? 40 : 90)));
            if (at.isAfter(now.toInstant())) return;
            boolean reached = t == tries && roll < 90;
            Interaction c = new Interaction(Source.BINOTEL, id + "-cb" + t, at);
            c.setChannel("Телефон (Binotel)");
            c.setChatId(missed.getChatId());
            c.setDirection(Direction.OUT);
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

    static final List<String> TG_CHATS = List.of("Підтримка МІС — КНП «Центр ПМСД №1»", "Сімейні лікарі — чат підтримки МІС",
            "КНП «Міська лікарня №5» — МІС", "Особисті повідомлення боту");

    /** Розмова в месенджері або листування: назва чату, тривалість від першого до останнього повідомлення. */
    private static void chat(Interaction it, Source src, Random rnd, ZonedDateTime ts, Client cl) {
        switch (src) {
            case TELEGRAM -> { it.setChannel("Telegram"); it.setChatId(pick(rnd, TG_CHATS)); }
            case VIBER -> { it.setChannel("Viber"); it.setChatId("Viber-бот підтримки МІС"); }
            case WHATSAPP -> { it.setChannel("WhatsApp"); it.setChatId(Phones.pretty(cl.phone())); it.setCustomerPhone(cl.phone()); }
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
