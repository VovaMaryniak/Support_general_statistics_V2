package ua.supportstats.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * Підказки для історії змін з контролера: який запис змінено і що саме.
 * Сам запис в історію робить {@code AuditInterceptor} після успішної дії.
 */
public final class Audit {
    public static final String TARGET = "audit.target";
    public static final String CHANGES = "audit.changes";
    public static final String SKIP = "audit.skip";

    /** Запис, якого стосується дія. */
    public record Target(Long id, String label, String link) {
    }

    private Audit() {
    }

    public static void target(Long id, String label, String link) {
        set(TARGET, new Target(id, label == null ? "" : label, link == null ? "" : link));
    }

    /** Порівняти знімки «до» і «після» (поле → значення) і запам’ятати відмінності. */
    public static void changes(Map<String, String> before, Map<String, String> after) {
        List<String> lines = diff(before, after);
        if (!lines.isEmpty()) set(CHANGES, lines);
    }

    /** Не записувати цю дію в історію. */
    public static void skip() {
        set(SKIP, Boolean.TRUE);
    }

    public static List<String> diff(Map<String, String> before, Map<String, String> after) {
        List<String> out = new ArrayList<>();
        for (var e : after.entrySet()) {
            String was = norm(before.get(e.getKey())), now = norm(e.getValue());
            if (!Objects.equals(was, now)) out.add(e.getKey() + ": " + show(was) + " → " + show(now));
        }
        return out;
    }

    /** Зручний конструктор знімка: snapshot("Назва", title, "Статус", status, …). */
    public static Map<String, String> snapshot(Object... pairs) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) m.put(String.valueOf(pairs[i]), pairs[i + 1] == null ? "" : String.valueOf(pairs[i + 1]));
        return m;
    }

    private static String norm(String s) {
        return s == null ? "" : s.strip().replaceAll("\\s+", " ");
    }

    private static String show(String s) {
        if (s.isEmpty()) return "—";
        return "«" + (s.length() > 120 ? s.substring(0, 119) + "…" : s) + "»";
    }

    private static void set(String key, Object value) {
        RequestAttributes ra = RequestContextHolder.getRequestAttributes();
        if (ra != null) ra.setAttribute(key, value, RequestAttributes.SCOPE_REQUEST);
    }
}
