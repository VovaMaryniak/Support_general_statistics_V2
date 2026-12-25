package ua.supportstats.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

import jakarta.persistence.*;

/** Період, коли менеджер виконує обов'язки керівника відділу технічної підтримки (має його права). */
@Entity
@Table(name = "acting_heads")
public class ActingHead {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "user_id")
    private AppUser user;

    @Column(name = "from_date", nullable = false)
    private LocalDate fromDate;

    @Column(name = "to_date", nullable = false)
    private LocalDate toDate;

    @Column(nullable = false, length = 500)
    private String note = "";

    @Column(name = "created_by", nullable = false, length = 200)
    private String createdBy = "";

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected ActingHead() {
    }

    public ActingHead(AppUser user, LocalDate fromDate, LocalDate toDate, String note, String createdBy) {
        this.user = user;
        this.fromDate = fromDate;
        this.toDate = toDate;
        this.note = note == null ? "" : note;
        this.createdBy = createdBy == null ? "" : createdBy;
    }

    public boolean isActive(LocalDate day) {
        return !day.isBefore(fromDate) && !day.isAfter(toDate);
    }

    public boolean isUpcoming(LocalDate day) {
        return fromDate.isAfter(day);
    }

    public boolean isPast(LocalDate day) {
        return toDate.isBefore(day);
    }

    public long getDays() {
        return ChronoUnit.DAYS.between(fromDate, toDate) + 1;
    }

    public void endOn(LocalDate day) {
        this.toDate = day;
    }

    public Long getId() { return id; }
    public AppUser getUser() { return user; }
    public LocalDate getFromDate() { return fromDate; }
    public LocalDate getToDate() { return toDate; }
    public String getNote() { return note; }
    public String getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
}
