package ua.supportstats.domain;

/** Джерело звернення. */
public enum Source {
    JIRA("Jira Service Management", "#2563eb"),
    BINOTEL("Дзвінки (Binotel)", "#16a34a"),
    OUTLOOK("Outlook", "#0891b2"),
    TELEGRAM("Telegram", "#0ea5e9"),
    VIBER("Viber", "#7c3aed"),
    WHATSAPP("WhatsApp", "#15803d"),
    EXCEL("Дзвінки (Excel)", "#ca8a04"),
    MANUAL("Ручна фіксація", "#db2777");

    private final String label;
    private final String color;

    Source(String label, String color) {
        this.label = label;
        this.color = color;
    }

    public String getLabel() {
        return label;
    }

    public String getColor() {
        return color;
    }

    public String code() {
        return name().toLowerCase();
    }
}
