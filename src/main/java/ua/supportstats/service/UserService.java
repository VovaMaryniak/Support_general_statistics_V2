package ua.supportstats.service;

import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.AppUser;
import ua.supportstats.repo.AppUserRepository;

@Service
public class UserService implements UserDetailsService {
    private static final Logger log = LoggerFactory.getLogger(UserService.class);
    public static final int MIN_PASSWORD = 8;

    private final AppUserRepository repo;
    private final PasswordEncoder encoder;
    private final AppProperties props;
    private final DemoDataService demo;
    private final ua.supportstats.repo.BaRequestRepository requests;
    private final ManagerNameService names;

    public UserService(AppUserRepository repo, PasswordEncoder encoder, AppProperties props, DemoDataService demo,
                       ua.supportstats.repo.BaRequestRepository requests, ManagerNameService names) {
        this.requests = requests;
        this.names = names;
        this.repo = repo;
        this.encoder = encoder;
        this.props = props;
        this.demo = demo;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String username) {
        AppUser u = repo.findByUsernameIgnoreCase(username.strip())
                .orElseThrow(() -> new UsernameNotFoundException(username));
        return User.withUsername(u.getUsername()).password(u.getPasswordHash())
                .roles(u.getRole().name()).disabled(!u.isEnabled()).build();
    }

    /** При старті: перший адміністратор з .env і, за бажанням, тестові дані. */
    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void bootstrap() {
        if (repo.count() == 0) {
            String pwd = props.admin().password();
            if (pwd == null || pwd.isBlank()) {
                log.warn("Користувачів немає, а APP_ADMIN_PASSWORD не задано: увійти буде неможливо. Задайте його в .env");
            } else {
                repo.save(new AppUser(props.admin().username(), "Керівник відділу", encoder.encode(pwd), AppUser.Role.ADMIN));
                log.info("Створено адміністратора «{}»", props.admin().username());
            }
        }
        if (demo.isOutdated()) {
            log.info("Тестові дані оновлено до нової версії: {} звернень", demo.upgrade());
        } else if (props.demoData() && !demo.hasDemo()) {
            log.info("Створено тестових звернень: {}", demo.generate(60));
        }
    }

    @EventListener
    @Transactional
    public void onLogin(AuthenticationSuccessEvent e) {
        repo.findByUsernameIgnoreCase(e.getAuthentication().getName()).ifPresent(u -> u.setLastLoginAt(Instant.now()));
    }

    public List<AppUser> all() {
        return repo.findAllByOrderByUsername();
    }

    /** Керівник відділу технічної підтримки в системі лише один. */
    public static final String ONE_HEAD = "Керівник відділу технічної підтримки може бути лише один. Нового користувача можна додати лише як менеджера технічної підтримки";

    @Transactional
    public AppUser create(String username, String fullName, String password, AppUser.Role role) {
        String name = checkUsername(username, null);
        if (role == AppUser.Role.ADMIN && repo.countByRole(AppUser.Role.ADMIN) > 0) throw new IllegalArgumentException(ONE_HEAD);
        checkPassword(password);
        AppUser u = repo.saveAndFlush(new AppUser(name, fullName == null ? "" : fullName.strip(), encoder.encode(password), role));
        names.linkPending(); // звернення, де вже стоїть саме це ім'я, прив'язуються до нового користувача
        return u;
    }

    @Transactional
    /**
     * Змінює дані користувача.
     *
     * @return true, якщо змінено логін поточного користувача (йому треба увійти заново)
     */
    public boolean update(long id, String username, String fullName, AppUser.Role role, boolean enabled, String currentUser) {
        AppUser u = repo.findById(id).orElseThrow(() -> new IllegalArgumentException("Користувача не знайдено"));
        String newName = username == null || username.isBlank() ? u.getUsername() : checkUsername(username, u.getId());
        boolean self = u.getUsername().equalsIgnoreCase(currentUser);
        if (self && (!enabled || role != AppUser.Role.ADMIN) && u.getRole() == AppUser.Role.ADMIN) {
            throw new IllegalArgumentException("Не можна вимкнути себе або зняти з себе роль керівника відділу");
        }
        if (u.getRole() == AppUser.Role.ADMIN && (role != AppUser.Role.ADMIN || !enabled)
                && repo.countByRoleAndEnabledTrue(AppUser.Role.ADMIN) <= 1) {
            throw new IllegalArgumentException("Має залишитися хоча б один активний керівник відділу технічної підтримки");
        }
        if (role == AppUser.Role.ADMIN && u.getRole() != AppUser.Role.ADMIN && repo.countByRole(AppUser.Role.ADMIN) > 0)
            throw new IllegalArgumentException(ONE_HEAD);
        boolean renamedSelf = self && !newName.equals(u.getUsername());
        u.setUsername(newName);
        u.setFullName(fullName == null ? "" : fullName.strip());
        u.setRole(role);
        u.setEnabled(enabled);
        repo.saveAndFlush(u);
        // звернення прив'язані до користувача за id — нове ПІБ показується всюди саме
        names.linkPending();
        return renamedSelf;
    }

    /** Перевіряє формат і унікальність логіна; exceptId — користувач, якого перейменовують. */
    private String checkUsername(String username, Long exceptId) {
        String name = username == null ? "" : username.strip();
        if (!name.matches("[A-Za-z0-9._@-]{3,100}")) {
            throw new IllegalArgumentException("Логін: 3–100 символів, латиниця, цифри та . _ @ -");
        }
        repo.findByUsernameIgnoreCase(name).filter(o -> !o.getId().equals(exceptId)).ifPresent(o -> {
            throw new IllegalArgumentException("Логін «" + name + "» уже зайнятий");
        });
        return name;
    }

    @Transactional
    public void setPassword(long id, String password) {
        checkPassword(password);
        repo.findById(id).orElseThrow(() -> new IllegalArgumentException("Користувача не знайдено"))
                .setPasswordHash(encoder.encode(password));
    }

    @Transactional
    public void changeOwnPassword(String username, String current, String next) {
        AppUser u = repo.findByUsernameIgnoreCase(username).orElseThrow();
        if (!encoder.matches(current, u.getPasswordHash())) throw new IllegalArgumentException("Поточний пароль невірний");
        checkPassword(next);
        u.setPasswordHash(encoder.encode(next));
    }

    /**
     * Видаляє користувача. Його запити до БА лишаються з ім'ям автора; звернення не змінюються.
     *
     * @return видалений користувач (для повідомлення і завершення його сесій)
     */
    @Transactional
    public AppUser delete(long id, String currentUser) {
        AppUser u = byId(id);
        if (u.getUsername().equalsIgnoreCase(currentUser)) {
            throw new IllegalArgumentException("Не можна видалити власний обліковий запис");
        }
        if (u.getRole() == AppUser.Role.ADMIN && u.isEnabled() && repo.countByRoleAndEnabledTrue(AppUser.Role.ADMIN) <= 1) {
            throw new IllegalArgumentException("Має залишитися хоча б один активний керівник відділу технічної підтримки");
        }
        requests.rememberManagerName(u.getId(), u.getDisplayName());
        requests.rememberReceiverName(u.getId(), u.getDisplayName());
        names.beforeDelete(u);
        repo.delete(u);
        log.info("Видалено користувача «{}» (видалив {})", u.getUsername(), currentUser);
        return u;
    }

    public long requestCount(long userId) {
        return requests.countByManagerId(userId);
    }

    public AppUser byId(long id) {
        return repo.findById(id).orElseThrow(() -> new IllegalArgumentException("Користувача не знайдено"));
    }

    public AppUser byUsername(String username) {
        // На одній сторінці поточного користувача шукають кілька разів (меню, лічильники, права) —
        // для GET-запиту читаємо з бази один раз і запам'ятовуємо до кінця запиту
        var attrs = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if (username == null || !(attrs instanceof org.springframework.web.context.request.ServletRequestAttributes sra)
                || !"GET".equals(sra.getRequest().getMethod())) {
            return username == null ? null : repo.findByUsernameIgnoreCase(username).orElse(null);
        }
        String key = "app.user." + username.toLowerCase(java.util.Locale.ROOT);
        Object cached = sra.getRequest().getAttribute(key);
        if (cached instanceof AppUser u) return u;
        if (cached != null) return null; // уже шукали — не знайдено
        AppUser u = repo.findByUsernameIgnoreCase(username).orElse(null);
        sra.getRequest().setAttribute(key, u == null ? Boolean.FALSE : u);
        return u;
    }

    private static void checkPassword(String p) {
        if (p == null || p.length() < MIN_PASSWORD) {
            throw new IllegalArgumentException("Пароль має містити щонайменше " + MIN_PASSWORD + " символів");
        }
    }
}
