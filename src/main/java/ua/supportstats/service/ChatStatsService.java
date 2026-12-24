package ua.supportstats.service;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.Source;

/**
 * Статистика по чатах: Viber, Telegram, WhatsApp, Jira Service Management, Outlook.
 * Рахується наживо зі звернень, які програма отримує автоматично (опитування API і вебхуки).
 * Jira та Outlook бачать лише керівник відділу і менеджери, відповідальні за ці напрямки.
 */
@Service
public class ChatStatsService {
    /** Джерела сторінки в порядку показу. */
    public static final List<Source> CHAT_SOURCES = List.of(Source.VIBER, Source.TELEGRAM, Source.WHATSAPP, Source.JIRA, Source.OUTLOOK);
    /** Без відповіді: звернення, на яке ще не відповів жоден співробітник (немає менеджера). */
    private static final String NO_ANSWER = "(i.manager_id IS NULL AND i.manager = '')";
    /** Тривалість розмови, хв: від першого до останнього повідомлення. */
    private static final String DURATION = "(EXTRACT(EPOCH FROM (i.last_message_at - i.created_at)) / 60.0)::float8";

    public record SourceStat(Source source, long n, long unanswered, Double avgMinutes, long chats) {
        public int answeredPct() { return n == 0 ? 0 : (int) Math.round((n - unanswered) * 100.0 / n); }
    }

    /** Рядок таблиці «За чатами» або «За менеджерами». */
    public record Row(Source source, String label, String sub, long n, long unanswered, Double avgMinutes, Instant last) {
    }

    public record Series(String label, String color, long[] data) {
    }

    public record Stats(long total, long prevTotal, long unanswered, Double avgMinutes, long chats,
                        List<SourceStat> bySource, List<String> days, List<Series> daily, long[] byHour,
                        List<Row> byChat, List<Row> byManager) {
        public int answeredPct() { return total == 0 ? 0 : (int) Math.round((total - unanswered) * 100.0 / total); }
        public Integer delta() {
            if (prevTotal == 0) return null;
            return (int) Math.round((total - prevTotal) * 100.0 / prevTotal);
        }
        public long maxManager() { return byManager.stream().mapToLong(Row::n).max().orElse(1); }
        public long maxHour() { return Math.max(1, Arrays.stream(byHour).max().orElse(1)); }
        public long maxSource() { return bySource.stream().mapToLong(SourceStat::n).max().orElse(1); }
        /** Месенджери (Viber, Telegram, WhatsApp) — рахуються загально по команді. */
        public List<SourceStat> messengers() { return bySource.stream().filter(x -> !DirectionService.isDirection(x.source())).toList(); }
        public long messengersTotal() { return messengers().stream().mapToLong(SourceStat::n).sum(); }
        public long maxMessenger() { return Math.max(1, messengers().stream().mapToLong(SourceStat::n).max().orElse(1)); }
        /** Outlook і Jira — за відповідальним менеджером. */
        public List<SourceStat> directions() { return bySource.stream().filter(x -> DirectionService.isDirection(x.source())).toList(); }
        public long directionsTotal() { return directions().stream().mapToLong(SourceStat::n).sum(); }
        public long managersTotal() { return byManager.stream().mapToLong(Row::n).sum(); }
        /** Чати, де є звернення без відповіді. */
        public List<Row> waiting() {
            return byChat.stream().filter(r -> r.unanswered() > 0)
                    .sorted(java.util.Comparator.comparingLong(Row::unanswered).reversed()).limit(8).toList();
        }
        public long waitingChats() { return byChat.stream().filter(r -> r.unanswered() > 0).count(); }
        public List<Row> chatTop() { return byChat.subList(0, Math.min(8, byChat.size())); }
        public List<Row> chatRest() { return byChat.size() <= 8 ? List.of() : byChat.subList(8, byChat.size()); }
    }

    private final NamedParameterJdbcTemplate jdbc;
    private final DirectionService directions;
    private final People people;
    private final ZoneId zone;

    public ChatStatsService(NamedParameterJdbcTemplate jdbc, DirectionService directions, People people, AppProperties props) {
        this.jdbc = jdbc;
        this.directions = directions;
        this.people = people;
        this.zone = props.timeZone();
    }

    /** Джерела, які бачить користувач: месенджери — усі; Jira і Outlook — керівник і відповідальні за напрямок. */
    public List<Source> allowedSources(AppUser user, boolean admin) {
        List<Source> mine = user == null ? List.of() : directions.directionsOf(user);
        return CHAT_SOURCES.stream().filter(s -> !DirectionService.isDirection(s) || admin || mine.contains(s)).toList();
    }

    @Transactional(readOnly = true)
    public Stats compute(LocalDate from, LocalDate to, List<Source> sources) {
        return compute(from, to, sources, sources.stream().filter(DirectionService::isDirection).toList());
    }

    /**
     * @param managerSources джерела для розбивки «За менеджерами». Месенджери — загальні чати, тож у розбивку
     *                       потрапляють лише Jira та Outlook (за відповідальними менеджерами).
     */
    @Transactional(readOnly = true)
    public Stats compute(LocalDate from, LocalDate to, List<Source> sources, List<Source> managerSources) {
        if (sources.isEmpty()) {
            return new Stats(0, 0, 0, null, 0, List.of(), List.of(), List.of(), new long[24], List.of(), List.of());
        }
        MapSqlParameterSource p = params(from, to, sources);
        String where = " FROM interactions i WHERE i.source IN (:sources) AND i.direction <> 'OUT'"
                + " AND i.created_at >= :from AND i.created_at < :to";

        // За джерелами
        Map<Source, SourceStat> bySource = new LinkedHashMap<>();
        jdbc.query("SELECT i.source, count(*), count(*) FILTER (WHERE " + NO_ANSWER + "),"
                + " avg(" + DURATION + ") FILTER (WHERE i.last_message_at > i.created_at),"
                + " count(DISTINCT nullif(i.chat_id, ''))" + where + " GROUP BY i.source", p, rs -> {
            Source s = Source.valueOf(rs.getString(1));
            bySource.put(s, new SourceStat(s, rs.getLong(2), rs.getLong(3), (Double) rs.getObject(4, Double.class), rs.getLong(5)));
        });
        List<SourceStat> sourceList = sources.stream()
                .map(s -> bySource.getOrDefault(s, new SourceStat(s, 0, 0, null, 0))).toList();
        long total = sourceList.stream().mapToLong(SourceStat::n).sum();
        long unanswered = sourceList.stream().mapToLong(SourceStat::unanswered).sum();
        Double avg = jdbc.queryForObject("SELECT avg(" + DURATION + ")" + where + " AND i.last_message_at > i.created_at", p, Double.class);
        Long chats = jdbc.queryForObject("SELECT count(DISTINCT i.source || ':' || i.chat_id)" + where + " AND i.chat_id <> ''", p, Long.class);

        // Попередній період такої самої довжини
        long days = Duration.between(from.atStartOfDay(), to.plusDays(1).atStartOfDay()).toDays();
        MapSqlParameterSource prev = params(from.minusDays(days), from.minusDays(1), sources);
        Long prevTotal = jdbc.queryForObject("SELECT count(*)" + where, prev, Long.class);

        // По днях (за джерелами)
        List<String> labels = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) labels.add(d.toString());
        Map<Source, long[]> daily = new LinkedHashMap<>();
        for (Source s : sources) daily.put(s, new long[labels.size()]);
        jdbc.query("SELECT i.source, (i.created_at AT TIME ZONE :tz)::date AS d, count(*)" + where + " GROUP BY 1, 2", p, rs -> {
            int idx = (int) (rs.getDate(2).toLocalDate().toEpochDay() - from.toEpochDay());
            long[] arr = daily.get(Source.valueOf(rs.getString(1)));
            if (arr != null && idx >= 0 && idx < arr.length) arr[idx] = rs.getLong(3);
        });
        List<Series> series = daily.entrySet().stream()
                .map(e -> new Series(e.getKey().getLabel(), e.getKey().getColor(), e.getValue())).toList();

        // По годинах доби
        long[] hours = new long[24];
        jdbc.query("SELECT EXTRACT(HOUR FROM i.created_at AT TIME ZONE :tz)::int, count(*)" + where + " GROUP BY 1", p,
                rs -> { hours[rs.getInt(1)] = rs.getLong(2); });

        // За чатами
        List<Row> byChat = jdbc.query("SELECT i.source, i.chat_id, count(*), count(*) FILTER (WHERE " + NO_ANSWER + "),"
                + " avg(" + DURATION + ") FILTER (WHERE i.last_message_at > i.created_at),"
                + " max(coalesce(i.last_message_at, i.created_at))" + where
                + " GROUP BY i.source, i.chat_id ORDER BY count(*) DESC LIMIT 100", p,
                (rs, n) -> new Row(Source.valueOf(rs.getString(1)), rs.getString(2), null, rs.getLong(3), rs.getLong(4),
                        (Double) rs.getObject(5, Double.class), instant(rs.getTimestamp(6))));

        // За менеджерами (поточне ПІБ; тезки — з логіном)
        Map<Long, String> labelsById = people.labels();
        List<Source> ms = managerSources.stream().filter(DirectionService::isDirection).filter(sources::contains).toList();
        String mWhere = where.replace("i.source IN (:sources)", "i.source IN (:msources)");
        p.addValue("msources", ms.isEmpty() ? List.of("-") : ms.stream().map(Enum::name).toList());
        List<Row> byManager = ms.isEmpty() ? List.of() : jdbc.query("SELECT i.manager_id, i.manager, count(*), count(*) FILTER (WHERE " + NO_ANSWER + "),"
                + " avg(" + DURATION + ") FILTER (WHERE i.last_message_at > i.created_at), max(i.created_at)" + mWhere
                + " GROUP BY i.manager_id, i.manager ORDER BY count(*) DESC", p, (rs, n) -> {
            long id = rs.getLong(1);
            boolean linked = !rs.wasNull();
            String label = linked ? labelsById.getOrDefault(id, rs.getString(2)) : rs.getString(2);
            String key = linked ? StatsService.USER_KEY + id : (rs.getString(2).isBlank() ? "none" : rs.getString(2));
            return new Row(null, label, key, rs.getLong(3), rs.getLong(4), (Double) rs.getObject(5, Double.class), instant(rs.getTimestamp(6)));
        });

        return new Stats(total, prevTotal == null ? 0 : prevTotal, unanswered, avg, chats == null ? 0 : chats,
                sourceList, labels, series, hours, byChat, byManager);
    }

    private MapSqlParameterSource params(LocalDate from, LocalDate to, List<Source> sources) {
        return new MapSqlParameterSource()
                .addValue("sources", sources.stream().map(Enum::name).toList())
                .addValue("from", Timestamp.from(from.atStartOfDay(zone).toInstant()))
                .addValue("to", Timestamp.from(to.plusDays(1).atStartOfDay(zone).toInstant()))
                .addValue("tz", zone.getId());
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    /** «1 год 25 хв», «12 хв», «2 дн 3 год». */
    public static String minutes(Double m) {
        if (m == null) return "—";
        long total = Math.round(m);
        if (total < 1) return "< 1 хв";
        if (total < 60) return total + " хв";
        long h = total / 60, mm = total % 60;
        if (h < 24) return mm == 0 ? h + " год" : h + " год " + mm + " хв";
        long d = h / 24, hh = h % 24;
        return hh == 0 ? d + " дн" : d + " дн " + hh + " год";
    }
}
