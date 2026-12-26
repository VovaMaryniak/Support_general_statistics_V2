package ua.supportstats.service;

import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Захист від підбору пароля: після кількох невдалих спроб вхід для логіна (і окремо — для IP-адреси)
 * тимчасово блокується. Успішний вхід скидає лічильник логіна.
 */
@Service
public class LoginGuard {
    private record Counter(int failures, long windowStart, long lockedUntil) {
    }

    private final ConcurrentHashMap<String, Counter> counters = new ConcurrentHashMap<>();
    private final int maxPerLogin;
    private final int maxPerIp;
    private final long windowMs;
    private final long lockMs;

    public LoginGuard(@Value("${app.security.login.max-attempts:5}") int maxPerLogin,
                      @Value("${app.security.login.max-attempts-ip:20}") int maxPerIp,
                      @Value("${app.security.login.lock-minutes:15}") long lockMinutes) {
        this.maxPerLogin = maxPerLogin;
        this.maxPerIp = maxPerIp;
        this.windowMs = Duration.ofMinutes(lockMinutes).toMillis();
        this.lockMs = Duration.ofMinutes(lockMinutes).toMillis();
    }

    private static String loginKey(String login) {
        return "u:" + (login == null ? "" : login.strip().toLowerCase(Locale.ROOT));
    }

    private static String ipKey(String ip) {
        return "ip:" + (ip == null ? "" : ip);
    }

    /** Скільки хвилин ще діє блокування (0 — вхід дозволено). */
    public long lockedMinutes(String login, String ip) {
        long now = System.currentTimeMillis();
        long until = Math.max(until(loginKey(login), now), until(ipKey(ip), now));
        return until <= now ? 0 : Math.max(1, (until - now + 59_999) / 60_000);
    }

    private long until(String key, long now) {
        Counter c = counters.get(key);
        return c == null ? 0 : c.lockedUntil();
    }

    /** Невдала спроба. Повертає true, якщо після неї вхід заблоковано. */
    public boolean failed(String login, String ip) {
        boolean a = hit(loginKey(login), maxPerLogin);
        boolean b = hit(ipKey(ip), maxPerIp);
        return a || b;
    }

    private boolean hit(String key, int max) {
        long now = System.currentTimeMillis();
        Counter c = counters.compute(key, (k, old) -> {
            if (old == null || now - old.windowStart() > windowMs) old = new Counter(0, now, 0);
            int n = old.failures() + 1;
            return new Counter(n, old.windowStart(), n >= max ? now + lockMs : old.lockedUntil());
        });
        return c.lockedUntil() > now;
    }

    public void succeeded(String login) {
        counters.remove(loginKey(login));
    }

    /** Керівник може зняти блокування з менеджера (наприклад, після скидання пароля). */
    public void unlock(String login) {
        counters.remove(loginKey(login));
    }

    @Scheduled(fixedDelay = 600_000)
    void cleanup() {
        long now = System.currentTimeMillis();
        counters.entrySet().removeIf(e -> e.getValue().lockedUntil() < now && now - e.getValue().windowStart() > windowMs);
    }
}
