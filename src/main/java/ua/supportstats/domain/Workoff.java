package ua.supportstats.domain;

import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.*;

/**
 * Запис обліку часу менеджера. Відпрацювання: борг годин (OWED) і відпрацьоване (WORKED).
 * Напрацювання: понаднормово напрацьовані години (EARNED) і використані з них (USED).
 */
@Entity
@Table(name = "workoffs")
public class Workoff {
    public enum Kind {
        OWED("Години до відпрацювання", "warn"),
        WORKED("Відпрацювання", "ok"),
        EARNED("Напрацювання", "blue"),
        USED("Використано напрацювання", "violet");

        private final String label;
        private final String css;

        Kind(String label, String css) {
            this.label = label;
            this.css = css;
        }

        public String getLabel() { return label; }
        public String getCss() { return css; }
        /** Підрозділ сторінки: «workoff» — відпрацювання, «overtime» — напрацювання. */
        public String getSection() { return this == OWED || this == WORKED ? "workoff" : "overtime"; }
        public boolean isOvertime() { return this == EARNED || this == USED; }
        /** Додає до суми підрозділу (борг або напрацьоване), а не зменшує її. */
        public boolean isPlus() { return this == OWED || this == EARNED; }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "user_id")
    private AppUser user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Kind kind;

    @Column(name = "work_date", nullable = false)
    private LocalDate date;

    @Column(nullable = false)
    private int minutes;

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

    protected Workoff() {
    }

    public Workoff(AppUser user, Kind kind, LocalDate date, int minutes, String comment, AppUser author) {
        this.user = user;
        this.kind = kind;
        this.date = date;
        this.minutes = minutes;
        this.comment = comment == null ? "" : comment.strip();
        this.author = author;
        this.createdBy = author == null ? "" : author.getDisplayName();
    }

    /** «2 год 30 хв». */
    public String getDuration() {
        int h = minutes / 60, m = minutes % 60;
        if (h == 0) return m + " хв";
        return m == 0 ? h + " год" : h + " год " + m + " хв";
    }

    public Long getId() { return id; }
    public AppUser getUser() { return user; }
    public Kind getKind() { return kind; }
    public LocalDate getDate() { return date; }
    public int getMinutes() { return minutes; }
    public String getComment() { return comment; }
    public String getCreatedBy() { // вносити ці записи може лише керівник відділу, тож і старий текстовий підпис — керівника
        return author != null ? author.getSignature() : AppUser.headSignature(createdBy); }
    public Instant getCreatedAt() { return createdAt; }
}
