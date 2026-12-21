package ua.supportstats.domain;

import java.time.Instant;

import jakarta.persistence.*;

/** Запис довідника для картки звернення: категорія користувача (посада) або заклад. */
@Entity
@Table(name = "directory_items")
public class DirectoryItem {
    public enum Kind {
        POSITION("positions", "Категорія користувача", "Категорії користувачів", "категорію користувача", "Сімейний лікар", "customer_position"),
        ORG("orgs", "Заклад", "Заклади, з яких звертаються", "заклад", "КНП «Центр ПМСД №1»", "customer_org");

        private final String tab;
        private final String label;
        private final String title;
        private final String accusative;
        private final String example;
        private final String column;

        Kind(String tab, String label, String title, String accusative, String example, String column) {
            this.tab = tab;
            this.label = label;
            this.title = title;
            this.accusative = accusative;
            this.example = example;
            this.column = column;
        }

        public String getTab() { return tab; }
        public String getLabel() { return label; }
        public String getTitle() { return title; }
        public String getAccusative() { return accusative; }
        public String getExample() { return example; }
        /** Колонка в interactions, з якою зіставляється запис. */
        public String column() { return column; }
        public int maxLength() { return this == ORG ? 300 : 200; }

        public static Kind ofTab(String tab) {
            for (Kind k : values()) if (k.tab.equals(tab)) return k;
            return null;
        }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Kind kind;

    @Column(nullable = false, length = 300)
    private String name;

    /** Для закладу — адреса, ЄДРПОУ тощо; для категорії — пояснення. */
    @Column(nullable = false, length = 500)
    private String note = "";

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected DirectoryItem() {
    }

    public DirectoryItem(Kind kind, String name) {
        this.kind = kind;
        this.name = name;
    }

    public Long getId() { return id; }
    public Kind getKind() { return kind; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note == null ? "" : note; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public Instant getCreatedAt() { return createdAt; }
}
