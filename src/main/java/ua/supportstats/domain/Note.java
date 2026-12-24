package ua.supportstats.domain;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import jakarta.persistence.*;

/** Закладка або нагадування менеджера. Особистий запис: бачить і змінює лише власник. */
@Entity
@Table(name = "notes")
public class Note {
    /** Колір картки. */
    public enum Color {
        DEFAULT("Без кольору"), YELLOW("Жовтий"), GREEN("Зелений"), BLUE("Синій"), RED("Червоний"), VIOLET("Фіолетовий");

        private final String label;

        Color(String label) { this.label = label; }

        public String getLabel() { return label; }
        public String getCss() { return name().toLowerCase(); }
    }

    /** Повторення нагадування. */
    public enum Repeat {
        NONE("Один раз"), DAILY("Щодня"), WEEKDAYS("По буднях"), WEEKLY("Щотижня"), MONTHLY("Щомісяця");

        private final String label;

        Repeat(String label) { this.label = label; }

        public String getLabel() { return label; }

        /** Наступний час після {@code after}, зберігаючи годину й хвилини. */
        public Instant next(Instant from, Instant after, ZoneId zone) {
            ZonedDateTime t = from.atZone(zone);
            int guard = 0;
            do {
                t = switch (this) {
                    case DAILY -> t.plusDays(1);
                    case WEEKDAYS -> {
                        ZonedDateTime n = t.plusDays(1);
                        while (n.getDayOfWeek() == DayOfWeek.SATURDAY || n.getDayOfWeek() == DayOfWeek.SUNDAY) n = n.plusDays(1);
                        yield n;
                    }
                    case WEEKLY -> t.plusWeeks(1);
                    case MONTHLY -> t.plusMonths(1);
                    case NONE -> throw new IllegalStateException();
                };
            } while (!t.toInstant().isAfter(after) && ++guard < 5000);
            return t.toInstant();
        }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    private AppUser owner;

    @Column(nullable = false, length = 200)
    private String title;
    @Column(nullable = false, length = 4000)
    private String body = "";
    @Column(nullable = false, length = 2000)
    private String url = "";
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Color color = Color.DEFAULT;
    @Column(nullable = false)
    private boolean pinned;
    @Column(name = "remind_at")
    private Instant remindAt;
    @Enumerated(EnumType.STRING)
    @Column(name = "repeat_rule", nullable = false, length = 20)
    private Repeat repeat = Repeat.NONE;
    @Column(nullable = false)
    private boolean done;
    @Column(name = "done_at")
    private Instant doneAt;
    /** Коли показали сповіщення для поточного часу нагадування (щоб не показувати двічі). */
    @Column(name = "notified_at")
    private Instant notifiedAt;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected Note() {
    }

    public Note(AppUser owner) {
        this.owner = owner;
    }

    public void update(String title, String body, String url, Color color, boolean pinned, Instant remindAt, Repeat repeat) {
        boolean timeChanged = remindAt == null ? this.remindAt != null : !remindAt.equals(this.remindAt);
        this.title = title;
        this.body = body;
        this.url = url;
        this.color = color;
        this.pinned = pinned;
        this.remindAt = remindAt;
        this.repeat = remindAt == null ? Repeat.NONE : repeat;
        if (timeChanged) {
            notifiedAt = null;
            if (remindAt != null && remindAt.isAfter(Instant.now())) reopen();
        }
        updatedAt = Instant.now();
    }

    /** Виконано: разове — закривається, повторюване — переноситься на наступний раз. */
    public void complete(ZoneId zone) {
        if (remindAt != null && repeat != Repeat.NONE) {
            remindAt = repeat.next(remindAt, Instant.now(), zone);
            notifiedAt = null;
        } else {
            done = true;
            doneAt = Instant.now();
        }
        updatedAt = Instant.now();
    }

    public void reopen() {
        done = false;
        doneAt = null;
        updatedAt = Instant.now();
    }

    public void snooze(Instant until) {
        remindAt = until;
        notifiedAt = null;
        reopen();
    }

    public void markNotified() { notifiedAt = Instant.now(); }
    public void togglePin() { pinned = !pinned; updatedAt = Instant.now(); }

    public boolean isReminder() { return remindAt != null; }
    /** Час настав, а нагадування не виконане. */
    public boolean isDue() { return remindAt != null && !done && !remindAt.isAfter(Instant.now()); }
    /** Нагадування на сьогодні, ще попереду. */
    public boolean isToday(ZoneId zone) {
        return remindAt != null && !done && !isDue()
                && remindAt.atZone(zone).toLocalDate().equals(java.time.LocalDate.now(zone));
    }

    public Long getId() { return id; }
    public AppUser getOwner() { return owner; }
    public String getTitle() { return title; }
    public String getBody() { return body; }
    public String getUrl() { return url; }
    public Color getColor() { return color; }
    public boolean isPinned() { return pinned; }
    public Instant getRemindAt() { return remindAt; }
    public Repeat getRepeat() { return repeat; }
    public boolean isDone() { return done; }
    public Instant getDoneAt() { return doneAt; }
    public Instant getNotifiedAt() { return notifiedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setRemindAtForTest(Instant at) { remindAt = at; notifiedAt = null; }
    public String getHost() {
        try {
            String h = java.net.URI.create(url).getHost();
            return h == null ? url : h.replaceFirst("^www\\.", "");
        } catch (IllegalArgumentException e) {
            return url;
        }
    }
}
