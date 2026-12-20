package ua.supportstats.web;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import ua.supportstats.service.Filters;

/** Швидкі кнопки періодів. */
public final class Presets {
    public record Preset(String label, String query, boolean active) {
    }

    private Presets() {
    }

    public static List<Preset> build(Filters f, ZoneId zone) {
        LocalDate t = LocalDate.now(zone);
        List<Preset> list = new ArrayList<>();
        add(list, f, "Сьогодні", t, t);
        add(list, f, "Вчора", t.minusDays(1), t.minusDays(1));
        add(list, f, "7 днів", t.minusDays(6), t);
        add(list, f, "14 днів", t.minusDays(13), t);
        add(list, f, "1 місяць", Filters.monthsBack(t, 1), t);
        add(list, f, "3 місяці", Filters.monthsBack(t, 3), t);
        add(list, f, "6 місяців", Filters.monthsBack(t, 6), t);
        add(list, f, "9 місяців", Filters.monthsBack(t, 9), t);
        add(list, f, "1 рік", Filters.monthsBack(t, 12), t);
        return list;
    }

    private static void add(List<Preset> list, Filters f, String label, LocalDate from, LocalDate to) {
        boolean active = f.from().equals(from) && f.to().equals(to);
        list.add(new Preset(label, f.withDates(from, to).query(), active));
    }
}
