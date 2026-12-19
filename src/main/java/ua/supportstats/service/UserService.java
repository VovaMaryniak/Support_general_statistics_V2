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

    public UserService(AppUserRepository repo, PasswordEncoder encoder, AppProperties props, DemoDataService demo) {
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
                repo.save(new AppUser(props.admin().username(), "Адміністратор", encoder.encode(pwd), AppUser.Role.ADMIN));
                log.info("Створено адміністратора «{}»", props.admin().username());
            }
        }
        if (props.demoData() && !demo.hasDemo()) {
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

    @Transactional
    public AppUser create(String username, String fullName, String password, AppUser.Role role) {
        String name = username == null ? "" : username.strip();
        if (!name.matches("[A-Za-z0-9._@-]{3,100}")) {
            throw new IllegalArgumentException("Логін: 3–100 символів, латиниця, цифри та . _ @ -");
        }
        if (repo.findByUsernameIgnoreCase(name).isPresent()) throw new IllegalArgumentException("Такий логін уже існує");
        checkPassword(password);
        return repo.save(new AppUser(name, fullName == null ? "" : fullName.strip(), encoder.encode(password), role));
    }

    @Transactional
    public void update(long id, String fullName, AppUser.Role role, boolean enabled, String currentUser) {
        AppUser u = repo.findById(id).orElseThrow();
        boolean self = u.getUsername().equalsIgnoreCase(currentUser);
        if (self && (!enabled || role != AppUser.Role.ADMIN) && u.getRole() == AppUser.Role.ADMIN) {
            throw new IllegalArgumentException("Не можна вимкнути себе або зняти з себе права адміністратора");
        }
        if (u.getRole() == AppUser.Role.ADMIN && (role != AppUser.Role.ADMIN || !enabled)
                && repo.countByRoleAndEnabledTrue(AppUser.Role.ADMIN) <= 1) {
            throw new IllegalArgumentException("Має залишитися хоча б один активний адміністратор");
        }
        u.setFullName(fullName == null ? "" : fullName.strip());
        u.setRole(role);
        u.setEnabled(enabled);
    }

    @Transactional
    public void setPassword(long id, String password) {
        checkPassword(password);
        repo.findById(id).orElseThrow().setPasswordHash(encoder.encode(password));
    }

    @Transactional
    public void changeOwnPassword(String username, String current, String next) {
        AppUser u = repo.findByUsernameIgnoreCase(username).orElseThrow();
        if (!encoder.matches(current, u.getPasswordHash())) throw new IllegalArgumentException("Поточний пароль невірний");
        checkPassword(next);
        u.setPasswordHash(encoder.encode(next));
    }

    public AppUser byUsername(String username) {
        return repo.findByUsernameIgnoreCase(username).orElse(null);
    }

    private static void checkPassword(String p) {
        if (p == null || p.length() < MIN_PASSWORD) {
            throw new IllegalArgumentException("Пароль має містити щонайменше " + MIN_PASSWORD + " символів");
        }
    }
}
