package ua.supportstats.service;

/** Нормалізація телефонів до формату 380XXXXXXXXX. */
public final class Phones {
    private Phones() {
    }

    public static String normalize(Object value) {
        if (value == null) return "";
        String text;
        if (value instanceof Double d && d == Math.rint(d)) {
            text = String.valueOf(d.longValue());
        } else {
            text = value.toString();
        }
        String digits = text.replaceAll("\\D+", "");
        if (digits.isEmpty()) return "";
        if (digits.length() == 10 && digits.startsWith("0")) return "38" + digits;
        if (digits.length() == 9) return "380" + digits;
        if (digits.length() == 11 && digits.startsWith("80")) return "3" + digits;
        return digits;
    }

    /** +380 67 123 45 67 для показу в інтерфейсі. */
    public static String pretty(String phone) {
        if (phone == null || phone.length() != 12 || !phone.startsWith("380")) return phone == null ? "" : phone;
        return "+380 " + phone.substring(3, 5) + " " + phone.substring(5, 8) + " " + phone.substring(8, 10) + " " + phone.substring(10);
    }
}
