package ua.supportstats.service;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.*;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.Source;

/** Підрахунок статистики (правила п. 5 ТЗ). */
@Service
public class StatsService {

    /** Звернення, що входять у статистику: без вихідних і без пропущених дзвінків. */
    public static final String COUNTABLE = "direction <> 'OUT' AND NOT (source = 'BINOTEL' AND status = 'missed')";
    public static final String MISSED = "source = 'BINOTEL' AND direction = 'IN' AND status = 'missed'";
    public static final String WITHOUT_CARD =
            "source = 'BINOTEL' AND direction = 'IN' AND status = 'answered' AND question = '' AND category_id IS NULL";

    public record Row(String label, String sub, String extra, long n, String color) {
    }

    /** Ключ фільтра «менеджер — користувач програми»: user:&lt;id&gt;. */
    public static final String USER_KEY = "user:";

    static long parseId(String key) {
        try {
            return Long.parseLong(key.substring(USER_KEY.length()));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public record Series(String label, String color, List<Long> data) {
    }

    /** Outlook і Jira — за відповідальним менеджером (призначає керівник у «Напрямках звернень»). */
    public record Responsible(String label, String key, long outlook, long jira) {
        public long total() { return outlook + jira; }
    }

    /** Чати месенджера — загально по команді, без прив’язки до менеджера. */
    public record Chat(String label, String source, String color, long n, long chats) {
    }

    public record Stats(long total, long previousTotal, double avgPerDay, long missed, long withoutCard,
                        List<String> dayLabels, List<Series> daily, List<Long> missedDaily,
                        List<Row> bySource, List<Row> byChannelChat, List<Row> byManager, List<Row> byCategory,
                        List<Row> monthly, List<Responsible> responsible, List<Chat> chats) {

        public long callsTotal() { return byManager.stream().mapToLong(Row::n).sum(); }
        public long responsibleTotal() { return responsible.stream().mapToLong(Responsible::total).sum(); }
        public long responsibleOutlook() { return responsible.stream().mapToLong(Responsible::outlook).sum(); }
        public long responsibleJira() { return responsible.stream().mapToLong(Responsible::jira).sum(); }
        public long chatsTotal() { return chats.stream().mapToLong(Chat::n).sum(); }
        public long maxResponsible() { return Math.max(1, responsible.stream().mapToLong(Responsible::total).max().orElse(1)); }
        public long maxChat() { return Math.max(1, chats.stream().mapToLong(Chat::n).max().orElse(1)); }
        /** Перші рядки «За каналом і чатом» — решта ховається під «Показати всі». */
        public List<Row> channelTop() { return byChannelChat.subList(0, Math.min(6, byChannelChat.size())); }
        public List<Row> channelRest() { return byChannelChat.size() <= 6 ? List.of() : byChannelChat.subList(6, byChannelChat.size()); }

        /** Зміна до попереднього періоду у відсотках (null, якщо порівнювати немає з чим). */
        public Integer changePercent() {
            if (previousTotal == 0) return null;
            return (int) Math.round((total - previousTotal) * 100.0 / previousTotal);
        }

        public long maxCategory() {
            return Math.max(1, byCategory.stream().mapToLong(Row::n).max().orElse(1));
        }

        public long maxManager() {
            return Math.max(1, byManager.stream().mapToLong(Row::n).max().orElse(1));
        }
    }

    private final NamedParameterJdbcTemplate jdbc;
    private final ZoneId zone;
    private final People people;

    public StatsService(NamedParameterJdbcTemplate jdbc, AppProperties props, People people) {
        this.jdbc = jdbc;
        this.people = people;
        this.zone = props.timeZone();
    }

    /** WHERE-умова за фільтрами (без умови підрахунку). */
    String where(Filters f, MapSqlParameterSource p) {
        // «Дзвінки (Excel)» на огляді не показуємо — дзвінки рахуються з Binotel
        StringBuilder w = new StringBuilder("created_at >= :fromTs AND created_at < :toTs AND source <> 'EXCEL'");
        p.addValue("fromTs", Timestamp.from(f.fromInstant(zone)));
        p.addValue("toTs", Timestamp.from(f.toInstantExclusive(zone)));
        p.addValue("tz", zone.getId());
        if (f.source() != null) {
            w.append(" AND source = :source");
            p.addValue("source", f.source().name());
        }
        if (!f.channel().isEmpty()) {
            w.append(" AND channel = :channel");
            p.addValue("channel", f.channel());
        }
        if (!f.line().isEmpty()) {
            w.append(" AND chat_id = :line");
            p.addValue("line", f.line());
        }
        String m = f.manager();
        if ("none".equals(m)) {
            w.append(" AND manager_id IS NULL AND manager = ''");
        } else if (m.startsWith(USER_KEY)) {
            p.addValue("managerId", parseId(m));
            w.append(" AND manager_id = :managerId");
        } else if (!m.isEmpty()) {
            w.append(" AND manager_id IS NULL AND manager = :manager");
            p.addValue("manager", m);
        }
        if ("none".equals(f.category())) {
            w.append(" AND category_id IS NULL");
        } else if (!f.category().isEmpty()) {
            try {
                p.addValue("category", Long.parseLong(f.category()));
                w.append(" AND category_id = :category");
            } catch (NumberFormatException ignored) {
            }
        }
        return w.toString();
    }

    private long count(String where, String extra, MapSqlParameterSource p) {
        Long n = jdbc.queryForObject("SELECT count(*) FROM interactions WHERE " + where + " AND " + extra, p, Long.class);
        return n == null ? 0 : n;
    }

    public Stats compute(Filters f) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        String w = where(f, p);
        String wc = w + " AND " + COUNTABLE;

        long total = count(w, COUNTABLE, p);
        MapSqlParameterSource pp = new MapSqlParameterSource();
        long previousTotal = count(where(f.previous(), pp), COUNTABLE, pp);

        List<LocalDate> days = new ArrayList<>();
        for (LocalDate d = f.from(); !d.isAfter(f.to()); d = d.plusDays(1)) days.add(d);

        Map<Source, Map<LocalDate, Long>> perSource = new TreeMap<>();
        jdbc.query("SELECT (created_at AT TIME ZONE :tz)::date AS day, source, count(*) AS n FROM interactions WHERE "
                + wc + " GROUP BY 1, 2", p, rs -> {
            perSource.computeIfAbsent(Source.valueOf(rs.getString("source")), k -> new HashMap<>())
                    .put(rs.getObject("day", LocalDate.class), rs.getLong("n"));
        });
        List<Series> daily = new ArrayList<>();
        perSource.forEach((s, vals) -> daily.add(new Series(s.getLabel(), s.getColor(),
                days.stream().map(d -> vals.getOrDefault(d, 0L)).toList())));

        Map<LocalDate, Long> missedMap = new HashMap<>();
        jdbc.query("SELECT (created_at AT TIME ZONE :tz)::date AS day, count(*) AS n FROM interactions WHERE " + w
                + " AND " + MISSED + " GROUP BY 1", p, rs -> {
            missedMap.put(rs.getObject("day", LocalDate.class), rs.getLong("n"));
        });

        List<Row> bySource = jdbc.query("SELECT source, count(*) n FROM interactions WHERE " + wc
                + " GROUP BY source ORDER BY n DESC", p, (rs, i) -> {
            Source s = Source.valueOf(rs.getString("source"));
            return new Row(s.getLabel(), s.name(), "", rs.getLong("n"), s.getColor());
        });
        // WhatsApp: кожен чат — окремий номер клієнта, тож показуємо одним рядком «особисті чати (N)»
        List<Row> byChannelChat = jdbc.query("SELECT source, channel, CASE WHEN source = 'WHATSAPP' THEN '' ELSE chat_id END chat, "
                + "count(*) n, count(DISTINCT chat_id) chats FROM interactions WHERE " + wc
                + " GROUP BY 1, 2, 3 ORDER BY n DESC, 2, 3", p, (rs, i) -> {
            Source s = Source.valueOf(rs.getString("source"));
            String chat = s == Source.WHATSAPP ? "Особисті чати з клієнтами (" + rs.getLong("chats") + ")" : rs.getString("chat");
            return new Row(rs.getString("channel"), chat, s.getLabel(), rs.getLong("n"), s.getColor());
        });
        // Групуємо за користувачем (id): двоє людей з однаковим ПІБ — окремі рядки; sub — ключ для фільтра
        Map<Long, String> labels = people.labels();
        // «За менеджером» — лише дзвінки Binotel (як на сторінці «Статистика дзвінків Binotel»)
        List<Row> byManager = jdbc.query("SELECT manager_id, CASE WHEN manager_id IS NULL THEN manager ELSE '' END raw, count(*) n "
                        + "FROM interactions WHERE " + wc + " AND source = 'BINOTEL' GROUP BY manager_id, raw ORDER BY n DESC, raw", p,
                (rs, i) -> {
                    long id = rs.getLong("manager_id");
                    boolean user = !rs.wasNull();
                    String raw = rs.getString("raw");
                    String label = user ? labels.getOrDefault(id, "—") : raw;
                    String key = user ? USER_KEY + id : (raw.isEmpty() ? "none" : raw);
                    return new Row(label, key, "", rs.getLong("n"), null);
                });
        List<Responsible> responsible = jdbc.query("SELECT manager_id, CASE WHEN manager_id IS NULL THEN manager ELSE '' END raw, "
                        + "count(*) FILTER (WHERE source = 'OUTLOOK') o, count(*) FILTER (WHERE source = 'JIRA') j "
                        + "FROM interactions WHERE " + wc + " AND source IN ('OUTLOOK', 'JIRA') GROUP BY manager_id, raw "
                        + "ORDER BY count(*) DESC, raw", p,
                (rs, i) -> {
                    long id = rs.getLong("manager_id");
                    boolean user = !rs.wasNull();
                    String raw = rs.getString("raw");
                    String label = user ? labels.getOrDefault(id, "—") : raw;
                    String key = user ? USER_KEY + id : (raw.isEmpty() ? "none" : raw);
                    return new Responsible(label, key, rs.getLong("o"), rs.getLong("j"));
                });
        Map<String, long[]> chatCounts = new HashMap<>();
        jdbc.query("SELECT source, count(*) n, count(DISTINCT nullif(chat_id, '')) chats FROM interactions WHERE " + wc
                + " AND source IN ('VIBER', 'TELEGRAM', 'WHATSAPP') GROUP BY source", p, rs -> {
            chatCounts.put(rs.getString("source"), new long[]{rs.getLong("n"), rs.getLong("chats")});
        });
        List<Chat> chats = new ArrayList<>();
        for (Source s : List.of(Source.TELEGRAM, Source.VIBER, Source.WHATSAPP)) {
            long[] v = chatCounts.getOrDefault(s.name(), new long[2]);
            chats.add(new Chat(s.getLabel(), s.name(), s.getColor(), v[0], v[1]));
        }
        List<Row> byCategory = jdbc.query("SELECT x.category_id, coalesce(c.name, '') AS name, x.n FROM ("
                + "SELECT category_id, count(*) n FROM interactions WHERE " + wc
                + " GROUP BY category_id ORDER BY n DESC LIMIT 10) x LEFT JOIN categories c ON c.id = x.category_id"
                + " ORDER BY x.n DESC", p, (rs, i) -> {
            String id = rs.getString("category_id");
            return new Row(rs.getString("name"), id == null ? "none" : id, "", rs.getLong("n"), null);
        });
        List<Row> monthly = jdbc.query("SELECT date_trunc('month', created_at AT TIME ZONE :tz)::date AS m, count(*) n "
                + "FROM interactions WHERE " + wc + " GROUP BY 1 ORDER BY 1", p, (rs, i) -> {
            YearMonth ym = YearMonth.from(rs.getObject("m", LocalDate.class));
            return new Row(Formats.month(ym), ym.toString(), "", rs.getLong("n"), null);
        });

        return new Stats(total, previousTotal, Math.round(total * 10.0 / f.days()) / 10.0,
                count(w, MISSED, p), count(w, WITHOUT_CARD, p),
                days.stream().map(LocalDate::toString).toList(), daily,
                days.stream().map(d -> missedMap.getOrDefault(d, 0L)).toList(),
                bySource, byChannelChat, byManager, byCategory, monthly, responsible, chats);
    }
}
