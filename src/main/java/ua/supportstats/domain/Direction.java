package ua.supportstats.domain;

public enum Direction {
    IN("Вхідне"), OUT("Вихідне");

    private final String label;

    Direction(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
