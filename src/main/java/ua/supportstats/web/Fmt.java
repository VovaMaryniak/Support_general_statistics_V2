package ua.supportstats.web;

import java.text.NumberFormat;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import org.springframework.stereotype.Component;

import ua.supportstats.config.AppProperties;
import ua.supportstats.service.Formats;
import ua.supportstats.service.Phones;

/** Форматування для шаблонів: ${@fmt.dt(...)} тощо. */
@Component("fmt")
public class Fmt {
    private static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("dd.MM HH:mm");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private final ZoneId zone;
    private final ua.supportstats.service.People people;

    public Fmt(AppProperties props, ua.supportstats.service.People people) {
        this.zone = props.timeZone();
        this.people = people;
    }

    /** Підпис людини: ПІБ, а якщо так звуть кількох — ПІБ і логін. */
    public String person(ua.supportstats.domain.AppUser u) {
        return people.label(u);
    }

    public String dt(Instant i) {
        return i == null ? "" : DT.format(i.atZone(zone));
    }

    /** Хвилини → «2 год 30 хв». */
    public String hm(int minutes) {
        return ua.supportstats.service.WorkoffService.hm(minutes);
    }

    public String date(LocalDate d) {
        return d == null ? "" : DATE.format(d);
    }

    /** «сьогодні 14:05», «вчора 09:12» або «18.12 10:00». */
    public String smart(Instant i) {
        if (i == null) return "";
        ZonedDateTime z = i.atZone(zone);
        LocalDate today = LocalDate.now(zone);
        if (z.toLocalDate().equals(today)) return "сьогодні " + TIME.format(z);
        if (z.toLocalDate().equals(today.minusDays(1))) return "вчора " + TIME.format(z);
        if (z.getYear() == today.getYear()) return SHORT.format(z);
        return DT.format(z);
    }

    /** Лише час «14:05». */
    public String time(Instant i) {
        return i == null ? "" : TIME.format(i.atZone(zone));
    }

    /** Заголовок дня: «Сьогодні», «Вчора», «Понеділок, 21.12.2026». */
    public String dayTitle(LocalDate d) {
        if (d == null) return "";
        LocalDate today = LocalDate.now(zone);
        if (d.equals(today)) return "Сьогодні";
        if (d.equals(today.minusDays(1))) return "Вчора";
        String[] names = {"Понеділок", "Вівторок", "Середа", "Четвер", "П’ятниця", "Субота", "Неділя"};
        return names[d.getDayOfWeek().getValue() - 1] + ", " + DATE.format(d);
    }

    /** Поля картки дзвінка для швидкого заповнення: [заклад, ПІБ, посада, питання, коментар, id категорії]. */
    public static String cardJson(ua.supportstats.domain.Interaction it) {
        return json(it.getCustomerOrg(), it.getCustomerName(), it.getCustomerPosition(), it.getQuestion(), it.getComment(),
                it.getCategory() == null ? "" : String.valueOf(it.getCategory().getId()));
    }

    /** Рядки як JSON-масив (для data-атрибутів, які читає JavaScript). */
    public static String json(String... values) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < values.length; i++) {
            if (i > 0) sb.append(',');
            sb.append('"');
            String v = values[i] == null ? "" : values[i];
            for (char c : v.toCharArray()) {
                switch (c) {
                    case '"' -> sb.append("\\\"");
                    case '\\' -> sb.append("\\\\");
                    case '\n' -> sb.append("\\n");
                    case '\r' -> sb.append("\\r");
                    case '\t' -> sb.append("\\t");
                    default -> { if (c < 0x20) sb.append(String.format("\\u%04x", (int) c)); else sb.append(c); }
                }
            }
            sb.append('"');
        }
        return sb.append(']').toString();
    }

    public String ago(Instant i) {
        if (i == null) return "ніколи";
        long min = Duration.between(i, Instant.now()).toMinutes();
        if (min < 1) return "щойно";
        if (min < 60) return min + " хв тому";
        if (min < 24 * 60) return (min / 60) + " год тому";
        return smart(i);
    }

    public String phone(String p) {
        return Phones.pretty(p);
    }

    public String duration(Integer sec) {
        return Formats.duration(sec);
    }

    /** Кодування значення для параметра адреси. */
    public String url(String v) {
        return java.net.URLEncoder.encode(v == null ? "" : v, java.nio.charset.StandardCharsets.UTF_8);
    }

    /** Відмінювання: plural(1, "чат", "чати", "чатів"). */
    public String plural(long n, String one, String few, String many) {
        return pluralStatic(n, one, few, many);
    }

    public static String pluralStatic(long n, String one, String few, String many) {
        long m = Math.abs(n) % 100, d = m % 10;
        return m >= 11 && m <= 14 ? many : d == 1 ? one : d >= 2 && d <= 4 ? few : many;
    }

    public String num(Number n) {
        return n == null ? "0" : NumberFormat.getIntegerInstance(Locale.forLanguageTag("uk")).format(n);
    }

    public String dec(double d) {
        NumberFormat f = NumberFormat.getNumberInstance(Locale.forLanguageTag("uk"));
        f.setMaximumFractionDigits(1);
        return f.format(d);
    }

    public long pct(long part, long max) {
        return max <= 0 ? 0 : Math.round(part * 100.0 / max);
    }

    /** Тривалість у хвилинах: «1 год 25 хв». */
    /** «щохвилини», «кожні 5 хвилин». */
    public static String every(int minutes) {
        if (minutes <= 1) return "щохвилини";
        int m10 = minutes % 10, m100 = minutes % 100;
        String w = m10 == 1 && m100 != 11 ? "хвилину" : m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14) ? "хвилини" : "хвилин";
        return (m10 == 1 && m100 != 11 ? "кожну " : "кожні ") + minutes + " " + w;
    }

    public String each(int minutes) {
        return every(minutes);
    }

    public String minutes(Double m) {
        return ua.supportstats.service.ChatStatsService.minutes(m);
    }
}
