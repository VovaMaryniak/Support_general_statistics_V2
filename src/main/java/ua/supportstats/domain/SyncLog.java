package ua.supportstats.domain;

import java.time.Instant;

import jakarta.persistence.*;

@Entity
@Table(name = "sync_log")
public class SyncLog {
    public enum Status { RUNNING, SUCCESS, ERROR }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Source source;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt = Instant.now();

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status = Status.RUNNING;

    @Column(name = "window_start")
    private Instant windowStart;

    @Column(name = "window_end")
    private Instant windowEnd;

    @Column(name = "created_count", nullable = false)
    private int createdCount;

    @Column(name = "updated_count", nullable = false)
    private int updatedCount;

    @Column(nullable = false, columnDefinition = "text")
    private String error = "";

    protected SyncLog() {
    }

    public SyncLog(Source source, Instant windowStart, Instant windowEnd) {
        this.source = source;
        this.windowStart = windowStart;
        this.windowEnd = windowEnd;
    }

    public void countCreated(boolean created) {
        if (created) createdCount++; else updatedCount++;
    }

    public Long getId() { return id; }
    public Source getSource() { return source; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public void setFinishedAt(Instant v) { finishedAt = v; }
    public Status getStatus() { return status; }
    public void setStatus(Status v) { status = v; }
    public Instant getWindowStart() { return windowStart; }
    public Instant getWindowEnd() { return windowEnd; }
    public int getCreatedCount() { return createdCount; }
    public int getUpdatedCount() { return updatedCount; }
    public String getError() { return error; }
    public void setError(String v) { error = v == null ? "" : v; }
}
