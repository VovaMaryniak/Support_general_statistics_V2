package ua.supportstats.service;

import java.time.YearMonth;

public final class Formats {
    private static final String[] MONTHS = {"Січень", "Лютий", "Березень", "Квітень", "Травень", "Червень",
            "Липень", "Серпень", "Вересень", "Жовтень", "Листопад", "Грудень"};

    private Formats() {
    }

    public static String month(YearMonth ym) {
        return MONTHS[ym.getMonthValue() - 1] + " " + ym.getYear();
    }

    public static String duration(Integer sec) {
        if (sec == null || sec == 0) return "";
        return sec >= 60 ? (sec / 60) + " хв " + (sec % 60) + " с" : sec + " с";
    }
}
