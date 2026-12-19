package ua.supportstats.web;

import java.time.DayOfWeek;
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
        add(list, f, "Цей тиждень", t.with(DayOfWeek.MONDAY), t);
        add(list, f, "7 днів", t.minusDays(6), t);
        add(list, f, "Цей місяць", t.withDayOfMonth(1), t);
        LocalDate pm = t.minusMonths(1);
        add(list, f, "Минулий місяць", pm.withDayOfMonth(1), pm.withDayOfMonth(pm.lengthOfMonth()));
        add(list, f, "30 днів", t.minusDays(29), t);
        add(list, f, "Цей рік", t.withDayOfYear(1), t);
        return list;
    }

    private static void add(List<Preset> list, Filters f, String label, LocalDate from, LocalDate to) {
        boolean active = f.from().equals(from) && f.to().equals(to);
        list.add(new Preset(label, f.withDates(from, to).query(), active));
    }
}
