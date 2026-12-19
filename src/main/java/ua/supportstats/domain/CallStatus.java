package ua.supportstats.domain;

/** Значення поля status для дзвінків. */
public final class CallStatus {
    public static final String ANSWERED = "answered";
    public static final String MISSED = "missed";

    private CallStatus() {
    }

    public static String label(String status) {
        if (ANSWERED.equals(status)) return "Прийнятий";
        if (MISSED.equals(status)) return "Пропущений";
        return status == null ? "" : status;
    }
}
