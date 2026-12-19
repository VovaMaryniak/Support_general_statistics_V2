package ua.supportstats.domain;

import java.time.Instant;

import jakarta.persistence.*;

/** Відсутність менеджера в період [startAt, endAt). */
@Entity
@Table(name = "absences")
public class Absence {
    public enum Type {
        DAY_OFF("Вихідний", "blue", true),
        VACATION("Відпустка", "ok", true),
        ABSENT("Був відсутній в зазначений час", "warn", false);

        private final String label;
        private final String css;
        private final boolean wholeDays;

        Type(String label, String css, boolean wholeDays) {
            this.label = label;
            this.css = css;
            this.wholeDays = wholeDays;
        }

        public String getLabel() { return label; }
        public String getCss() { return css; }
        /** Тип задається цілими днями (інакше — датою й часом). */
        public boolean isWholeDays() { return wholeDays; }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "user_id")
    private AppUser user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Type type;

    @Column(name = "start_at", nullable = false)
    private Instant startAt;

    @Column(name = "end_at", nullable = false)
    private Instant endAt;

    @Column(nullable = false, length = 500)
    private String comment = "";

    @Column(name = "created_by", nullable = false, length = 200)
    private String createdBy = "";

    /** Хто вніс запис (користувач); показується його поточне ПІБ. */
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "created_by_id")
    private AppUser author;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected Absence() {
    }

    public Absence(AppUser user, Type type, Instant startAt, Instant endAt, String comment, AppUser author) {
        this.user = user;
        this.type = type;
        this.startAt = startAt;
        this.endAt = endAt;
        this.comment = comment == null ? "" : comment.strip();
        this.author = author;
        this.createdBy = author == null ? "" : author.getDisplayName();
    }

    public boolean covers(Instant t) {
        return !t.isBefore(startAt) && t.isBefore(endAt);
    }

    public Long getId() { return id; }
    public AppUser getUser() { return user; }
    public Type getType() { return type; }
    public Instant getStartAt() { return startAt; }
    public Instant getEndAt() { return endAt; }
    public String getComment() { return comment; }
    public String getCreatedBy() { // вносити ці записи може лише керівник відділу, тож і старий текстовий підпис — керівника
        return author != null ? author.getSignature() : AppUser.headSignature(createdBy); }
    public Instant getCreatedAt() { return createdAt; }
}
