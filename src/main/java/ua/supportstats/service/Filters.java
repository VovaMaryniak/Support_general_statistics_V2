package ua.supportstats.service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;


import ua.supportstats.domain.Source;

/** Фільтри дашборду та списку звернень (з параметрів запиту). */
public record Filters(LocalDate from, LocalDate to, Source source, String channel, String manager,
                      String category, String q, String view, String line) {

    public static Filters of(Map<String, String> p, ZoneId zone) {
        LocalDate today = LocalDate.now(zone);
        LocalDate from = date(p.get("from"), monthsBack(today, 1)); // за замовчуванням — «1 місяць»
        LocalDate to = date(p.get("to"), today);
        if (from.isAfter(to)) {
            LocalDate t = from;
            from = to;
            to = t;
        }
        Source source = null;
        try {
            if (p.get("source") != null && !p.get("source").isBlank()) source = Source.valueOf(p.get("source").toUpperCase());
        } catch (IllegalArgumentException ignored) {
        }
        return new Filters(from, to, source, s(p.get("channel")), s(p.get("manager")), s(p.get("category")),
                s(p.get("q")), s(p.get("view")), s(p.get("line")));
    }

    /** Початок періоду «N місяців» до сьогодні включно (напр. 1 місяць: 21.11 – 20.12). */
    public static LocalDate monthsBack(LocalDate today, int months) {
        return today.minusMonths(months).plusDays(1);
    }

    private static String s(String v) {
        return v == null ? "" : v.strip();
    }

    private static LocalDate date(String v, LocalDate def) {
        try {
            return v == null || v.isBlank() ? def : LocalDate.parse(v);
        } catch (DateTimeParseException e) {
            return def;
        }
    }

    public long days() {
        return ChronoUnit.DAYS.between(from, to) + 1;
    }

    public Instant fromInstant(ZoneId zone) {
        return from.atStartOfDay(zone).toInstant();
    }

    public Instant toInstantExclusive(ZoneId zone) {
        return to.plusDays(1).atStartOfDay(zone).toInstant();
    }

    /** Попередній період такої самої довжини (для порівняння). */
    public Filters previous() {
        long d = days();
        return new Filters(from.minusDays(d), from.minusDays(1), source, channel, manager, category, q, view, line);
    }

    public Filters withDates(LocalDate f, LocalDate t) {
        return new Filters(f, t, source, channel, manager, category, q, view, line);
    }

    public Filters withSource(Source s) {
        return new Filters(from, to, s, channel, manager, category, q, view, line);
    }

    public Filters withView(String v) {
        return new Filters(from, to, source, channel, manager, category, q, v, line);
    }

    public Map<String, String> asParams() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("from", from.toString());
        m.put("to", to.toString());
        if (source != null) m.put("source", source.name());
        if (!channel.isEmpty()) m.put("channel", channel);
        if (!manager.isEmpty()) m.put("manager", manager);
        if (!category.isEmpty()) m.put("category", category);
        if (!q.isEmpty()) m.put("q", q);
        if (!view.isEmpty()) m.put("view", view);
        if (!line.isEmpty()) m.put("line", line);
        return m;
    }

    public String query() {
        return toQuery(asParams());
    }

    static String toQuery(Map<String, String> m) {
        StringBuilder sb = new StringBuilder();
        m.forEach((k, v) -> {
            if (!sb.isEmpty()) sb.append('&');
            sb.append(k).append('=').append(URLEncoder.encode(v, StandardCharsets.UTF_8));
        });
        return sb.toString();
    }

    /** Рядок запиту з заміненим (або доданим) параметром. */
    public String queryWith(String key, String value) {
        Map<String, String> m = asParams();
        m.put(key, value);
        return toQuery(m);
    }

    public boolean hasExtraFilters() {
        return source != null || !channel.isEmpty() || !manager.isEmpty() || !category.isEmpty() || !line.isEmpty();
    }
}
