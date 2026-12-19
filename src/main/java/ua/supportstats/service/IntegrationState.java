package ua.supportstats.service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Невеликі службові значення інтеграцій (offset, час останньої події). */
@Service
public class IntegrationState {
    private final JdbcTemplate jdbc;

    public IntegrationState(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<String> get(String name) {
        List<String> v = jdbc.queryForList("SELECT value FROM integration_state WHERE name = ?", String.class, name);
        return v.stream().findFirst();
    }

    public void put(String name, String value) {
        jdbc.update("""
                INSERT INTO integration_state (name, value, updated_at) VALUES (?, ?, now())
                ON CONFLICT (name) DO UPDATE SET value = EXCLUDED.value, updated_at = now()""", name, value);
    }

    public Optional<Instant> updatedAt(String name) {
        List<java.sql.Timestamp> v = jdbc.queryForList("SELECT updated_at FROM integration_state WHERE name = ?",
                java.sql.Timestamp.class, name);
        return v.stream().findFirst().map(java.sql.Timestamp::toInstant);
    }

    /** Позначає, що джерело щойно надіслало подію (для сторінки «Синхронізація»). */
    public void touch(String source) {
        put("last_event:" + source, Instant.now().toString());
    }

    public Optional<Instant> lastEvent(String source) {
        return updatedAt("last_event:" + source);
    }
}
