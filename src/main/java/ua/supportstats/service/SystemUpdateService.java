package ua.supportstats.service;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Анонси оновлень системи: список, лічильник непрочитаних, публікація керівником відділу. */
@Service
public class SystemUpdateService {
    public enum Kind {
        NEW("Нове"), IMPROVED("Покращення"), FIX("Виправлення"), SECURITY("Безпека");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }

        public static Kind parse(String s) {
            for (Kind k : values()) if (k.name().equalsIgnoreCase(s)) return k;
            return NEW;
        }
    }

    public record Entry(long id, LocalDate releasedOn, Kind kind, boolean adminOnly, String title, String body,
                        String createdBy) {
        /** Рядки опису — окремі пункти списку. */
        public List<String> points() {
            return Arrays.stream(body.split("\\R")).map(s -> s.strip().replaceFirst("^[-•*]\\s*", ""))
                    .filter(s -> !s.isEmpty()).toList();
        }
    }

    private final NamedParameterJdbcTemplate jdbc;

    public SystemUpdateService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Entry> list(boolean admin) {
        return jdbc.query("SELECT * FROM system_updates WHERE (:admin OR audience = 'ALL') ORDER BY released_on DESC, id DESC",
                Map.of("admin", admin), (rs, i) -> new Entry(rs.getLong("id"), rs.getObject("released_on", LocalDate.class),
                        Kind.parse(rs.getString("kind")), "ADMIN".equals(rs.getString("audience")), rs.getString("title"),
                        rs.getString("body"), rs.getString("created_by")));
    }

    public long seenId(long userId) {
        List<Long> v = jdbc.queryForList("SELECT updates_seen_id FROM app_users WHERE id = :id", Map.of("id", userId), Long.class);
        return v.isEmpty() ? 0 : v.get(0);
    }

    public long unread(long userId, boolean admin) {
        Long n = jdbc.queryForObject("""
                SELECT count(*) FROM system_updates
                WHERE (:admin OR audience = 'ALL') AND id > (SELECT updates_seen_id FROM app_users WHERE id = :id)""",
                Map.of("admin", admin, "id", userId), Long.class);
        return n == null ? 0 : n;
    }

    @Transactional
    public void markSeen(long userId) {
        jdbc.update("UPDATE app_users SET updates_seen_id = (SELECT coalesce(max(id), 0) FROM system_updates) WHERE id = :id",
                Map.of("id", userId));
    }

    @Transactional
    public long create(LocalDate date, Kind kind, boolean adminOnly, String title, String body, String author) {
        var p = params(date, kind, adminOnly, title, body).addValue("author", author == null ? "" : author);
        return jdbc.queryForObject("""
                INSERT INTO system_updates (released_on, kind, audience, title, body, created_by)
                VALUES (:date, :kind, :audience, :title, :body, :author) RETURNING id""", p, Long.class);
    }

    @Transactional
    public void update(long id, LocalDate date, Kind kind, boolean adminOnly, String title, String body) {
        jdbc.update("""
                UPDATE system_updates SET released_on = :date, kind = :kind, audience = :audience, title = :title,
                       body = :body, updated_at = now() WHERE id = :id""", params(date, kind, adminOnly, title, body).addValue("id", id));
    }

    @Transactional
    public void delete(long id) {
        jdbc.update("DELETE FROM system_updates WHERE id = :id", Map.of("id", id));
    }

    private static MapSqlParameterSource params(LocalDate date, Kind kind, boolean adminOnly, String title, String body) {
        return new MapSqlParameterSource().addValue("date", date == null ? LocalDate.now() : date).addValue("kind", kind.name())
                .addValue("audience", adminOnly ? "ADMIN" : "ALL").addValue("title", cut(title, 200)).addValue("body", cut(body, 8000));
    }

    private static String cut(String s, int max) {
        s = s == null ? "" : s.strip();
        return s.length() > max ? s.substring(0, max) : s;
    }
}
