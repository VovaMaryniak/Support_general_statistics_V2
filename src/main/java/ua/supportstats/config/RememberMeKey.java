package ua.supportstats.config;

import java.security.SecureRandom;
import java.util.HexFormat;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Секретний ключ підпису «Запам'ятати мене». Береться зі змінної середовища REMEMBER_ME_KEY,
 * а якщо її немає — генерується випадково один раз і зберігається в базі (не в коді).
 */
final class RememberMeKey {
    private static final String NAME = "security:remember_me_key";

    private RememberMeKey() {
    }

    static String resolve(JdbcTemplate jdbc) {
        String env = System.getenv("REMEMBER_ME_KEY");
        if (env != null && env.strip().length() >= 16) return env.strip();
        var existing = jdbc.queryForList("SELECT value FROM integration_state WHERE name = ?", String.class, NAME);
        if (!existing.isEmpty() && existing.get(0).length() >= 32) return existing.get(0);
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        String key = HexFormat.of().formatHex(b);
        jdbc.update("INSERT INTO integration_state (name, value, updated_at) VALUES (?, ?, now()) ON CONFLICT (name) DO NOTHING", NAME, key);
        return jdbc.queryForObject("SELECT value FROM integration_state WHERE name = ?", String.class, NAME);
    }
}
