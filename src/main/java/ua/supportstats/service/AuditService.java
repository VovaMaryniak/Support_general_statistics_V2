package ua.supportstats.service;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.AppUser;

/** Історія змін: запис і перегляд. */
@Service
public class AuditService {
    /** Модуль програми. adminOnly — історію бачить лише керівник відділу. */
    public enum Module {
        INTERACTIONS("Дзвінки та картки", "/interactions", false),
        BUGS("Баги та фідбек", "/bugs", false),
        REQUESTS("Запити до БА", "/requests", false),
        WORKOFFS("Відпрацювання та напрацювання", "/workoffs", false),
        INSTRUCTIONS("Інструкції МІС", "/instructions", false),
        TEMPLATES("Шаблони відповідей", "/templates", false),
        ABSENCES("Відсутність менеджерів", "/absences", true),
        DIRECTIONS("Напрямки звернень", "/directions", true),
        CATEGORIES("Категорії та довідники", "/categories", true),
        USERS("Менеджери технічної підтримки", "/users", true),
        SYNC("Синхронізація", "/sync", true),
        IMPORT("Імпорт Excel", "/import", true),
        ACCOUNT("Паролі", "/profile", true),
        AUTH("Входи в систему", "", true);

        private final String label;
        private final String path;
        private final boolean adminOnly;

        Module(String label, String path, boolean adminOnly) {
            this.label = label;
            this.path = path;
            this.adminOnly = adminOnly;
        }

        public String getLabel() { return label; }
        public String getPath() { return path; }
        public boolean isAdminOnly() { return adminOnly; }

        /** Модуль за адресою дії, або null — не записувати. */
        public static Module ofPath(String uri) {
            String first = uri.replaceFirst("^/", "").split("/", 2)[0];
            return switch (first) {
                case "interactions" -> INTERACTIONS;
                case "bugs" -> BUGS;
                case "requests" -> REQUESTS;
                case "workoffs" -> WORKOFFS;
                case "instructions" -> INSTRUCTIONS;
                case "templates" -> TEMPLATES;
                case "absences" -> ABSENCES;
                case "directions" -> DIRECTIONS;
                case "categories" -> CATEGORIES;
                case "users" -> USERS;
                case "sync", "demo" -> SYNC;
                case "import" -> IMPORT;
                case "profile" -> ACCOUNT;
                default -> null;
            };
        }
    }

    public enum Action {
        CREATE("Додано", "ok"), UPDATE("Змінено", "blue"), STATUS("Статус", "violet"), DELETE("Видалено", "danger"),
        IMPORT("Імпорт", "warn"), ACTION("Дія", ""), LOGIN("Вхід", ""), LOGIN_FAILED("Невдалий вхід", "danger");

        private final String label;
        private final String css;

        Action(String label, String css) {
            this.label = label;
            this.css = css;
        }

        public String getLabel() { return label; }
        public String getCss() { return css; }
    }

    public record Entry(long id, Instant at, Long userId, String userName, Module module, Action action, Long entityId,
                        String entityLabel, String link, String message, List<String> details, String ip) {
        public String getInitial() { return userName == null || userName.isBlank() ? "?" : userName.substring(0, 1).toUpperCase(); }
    }

    public record Query(Module module, Long userId, Action action, LocalDate from, LocalDate to, String q, Long entityId) {
    }

    public record Page(List<Entry> rows, long total, int page, int size) {
        public int pages() { return (int) Math.max(1, (total + size - 1) / size); }
        public boolean hasNext() { return page + 1 < pages(); }
        public boolean hasPrev() { return page > 0; }
    }

    private static final int KEEP_DAYS = 365;

    private final NamedParameterJdbcTemplate jdbc;
    private final ZoneId zone;

    public AuditService(NamedParameterJdbcTemplate jdbc, AppProperties props) {
        this.jdbc = jdbc;
        this.zone = props.timeZone();
    }

    public void log(AppUser user, String fallbackName, Module module, Action action, Long entityId, String label, String link,
                    String message, List<String> details, String ip) {
        jdbc.update("INSERT INTO audit_log (user_id, user_name, module, action, entity_id, entity_label, link, message, details, ip) "
                        + "VALUES (:u, :un, :m, :a, :e, :l, :link, :msg, :d, :ip)",
                new MapSqlParameterSource().addValue("u", user == null ? null : user.getId())
                        .addValue("un", cut(user == null ? fallbackName : user.getDisplayName(), 200))
                        .addValue("m", module.name()).addValue("a", action.name()).addValue("e", entityId)
                        .addValue("l", cut(label, 300)).addValue("link", cut(link, 300)).addValue("msg", cut(message, 1000))
                        .addValue("d", details == null ? "" : String.join("\n", details)).addValue("ip", cut(ip, 64)));
    }

    /** Модулі, історію яких може бачити користувач. */
    public static List<Module> visibleModules(boolean admin) {
        return Arrays.stream(Module.values()).filter(m -> admin || !m.isAdminOnly()).toList();
    }

    public Page search(Query q, boolean admin, int page, int size) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        String where = where(q, admin, p);
        Long total = jdbc.queryForObject("SELECT count(*) FROM audit_log a WHERE " + where, p, Long.class);
        p.addValue("lim", size).addValue("off", (long) page * size);
        List<Entry> rows = jdbc.query("SELECT a.*, coalesce(nullif(u.full_name, ''), u.username, a.user_name) AS who FROM audit_log a "
                + "LEFT JOIN app_users u ON u.id = a.user_id WHERE " + where + " ORDER BY a.at DESC, a.id DESC LIMIT :lim OFFSET :off", p, this::row);
        return new Page(rows, total == null ? 0 : total, page, size);
    }

    public List<Entry> forEntity(Module module, long entityId, int limit) {
        return jdbc.query("SELECT a.*, coalesce(nullif(u.full_name, ''), u.username, a.user_name) AS who FROM audit_log a LEFT JOIN app_users u ON u.id = a.user_id "
                        + "WHERE a.module = :m AND a.entity_id = :e ORDER BY a.at DESC, a.id DESC LIMIT :lim",
                new MapSqlParameterSource("m", module.name()).addValue("e", entityId).addValue("lim", limit), this::row);
    }

    /** Користувачі, що є в історії (для фільтра). */
    public List<Entry> people() {
        return jdbc.query("SELECT DISTINCT ON (a.user_id) a.*, coalesce(nullif(u.full_name, ''), u.username, a.user_name) AS who FROM audit_log a "
                + "LEFT JOIN app_users u ON u.id = a.user_id WHERE a.user_id IS NOT NULL AND a.module = 'INTERACTIONS' ORDER BY a.user_id, a.at DESC", new MapSqlParameterSource(), this::row);
    }

    @Scheduled(cron = "0 40 3 * * *", zone = "Europe/Kyiv")
    public void cleanup() {
        jdbc.update("DELETE FROM audit_log WHERE at < :t", new MapSqlParameterSource("t", Timestamp.from(Instant.now().minusSeconds(KEEP_DAYS * 86400L))));
    }

    private String where(Query q, boolean admin, MapSqlParameterSource p) {
        List<String> w = new ArrayList<>();
        w.add("a.module IN (:mods)");
        p.addValue("mods", visibleModules(admin).stream().map(Enum::name).toList());
        if (q.module() != null) {
            w.add("a.module = :m");
            p.addValue("m", q.module().name());
        }
        if (q.userId() != null) {
            w.add("a.user_id = :u");
            p.addValue("u", q.userId());
        }
        if (q.action() != null) {
            w.add("a.action = :a");
            p.addValue("a", q.action().name());
        }
        if (q.entityId() != null) {
            w.add("a.entity_id = :e");
            p.addValue("e", q.entityId());
        }
        if (q.from() != null) {
            w.add("a.at >= :from");
            p.addValue("from", Timestamp.from(q.from().atStartOfDay(zone).toInstant()));
        }
        if (q.to() != null) {
            w.add("a.at < :to");
            p.addValue("to", Timestamp.from(q.to().plusDays(1).atStartOfDay(zone).toInstant()));
        }
        if (q.q() != null && !q.q().isBlank()) {
            w.add("(a.message ILIKE :q OR a.entity_label ILIKE :q OR a.details ILIKE :q OR a.user_name ILIKE :q)");
            p.addValue("q", "%" + q.q().strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
        }
        return String.join(" AND ", w);
    }

    private static final Set<String> MODULES = Arrays.stream(Module.values()).map(Enum::name).collect(java.util.stream.Collectors.toSet());

    private Entry row(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        long uid = rs.getLong("user_id");
        Long userId = rs.wasNull() ? null : uid;
        long eid = rs.getLong("entity_id");
        Long entityId = rs.wasNull() ? null : eid;
        String d = rs.getString("details");
        String mod = rs.getString("module");
        Action action;
        try {
            action = Action.valueOf(rs.getString("action"));
        } catch (IllegalArgumentException e) {
            action = Action.ACTION;
        }
        return new Entry(rs.getLong("id"), rs.getTimestamp("at").toInstant(), userId, rs.getString("who"),
                MODULES.contains(mod) ? Module.valueOf(mod) : Module.SYNC, action, entityId, rs.getString("entity_label"),
                rs.getString("link"), rs.getString("message"), d == null || d.isBlank() ? List.of() : List.of(d.split("\n")), rs.getString("ip"));
    }

    private static String cut(String s, int n) {
        if (s == null) return "";
        return s.length() > n ? s.substring(0, n - 1) + "…" : s;
    }
}
