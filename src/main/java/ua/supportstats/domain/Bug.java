package ua.supportstats.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import jakarta.persistence.*;

/** Баг, з яким зверталися клієнти: після виправлення їм треба дати фідбек. */
@Entity
@Table(name = "bugs")
public class Bug {
    public enum Status {
        OPEN("Відкрито"), IN_PROGRESS("В роботі"), FIXED("Виправлено");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String getLabel() { return label; }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 300)
    private String title = "";

    @Column(nullable = false, length = 4000)
    private String description = "";

    /** Посилання на задачу в Jira тощо. */
    @Column(name = "tracker_url", nullable = false, length = 2000)
    private String trackerUrl = "";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.OPEN;

    /** Що виправлено / у якій версії — підставляється в текст повідомлення клієнтам. */
    @Column(name = "fix_note", nullable = false, length = 2000)
    private String fixNote = "";

    @Column(name = "fixed_at")
    private Instant fixedAt;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "created_by_id")
    private AppUser author;

    @Column(name = "created_by", nullable = false, length = 200)
    private String createdBy = "";

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @Column(nullable = false)
    private boolean demo;

    @OneToMany(mappedBy = "bug", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("reportedAt DESC, id DESC")
    private List<BugClient> clients = new ArrayList<>();

    protected Bug() {
    }

    public Bug(AppUser author) {
        this.author = author;
        this.createdBy = author == null ? "" : author.getDisplayName();
    }

    public void update(String title, String description, String trackerUrl) {
        this.title = title;
        this.description = description;
        this.trackerUrl = trackerUrl;
        this.updatedAt = Instant.now();
    }

    public void setStatus(Status s, String fixNote) {
        if (s == Status.FIXED && status != Status.FIXED) fixedAt = Instant.now();
        if (s != Status.FIXED) fixedAt = null;
        this.status = s;
        if (fixNote != null) this.fixNote = fixNote;
        this.updatedAt = Instant.now();
    }

    public long getNotifiedCount() { return clients.stream().filter(BugClient::isNotified).count(); }
    public long getPendingCount() { return clients.size() - getNotifiedCount(); }
    public long getNoAnswerCount() { return clients.stream().filter(c -> c.getFeedbackState() == BugClient.FeedbackState.NO_ANSWER).count(); }
    public long getWaitingCount() { return clients.stream().filter(c -> c.getFeedbackState() == BugClient.FeedbackState.WAITING).count(); }
    /** Виправлено, але ще не всім клієнтам повідомили. */
    public boolean isNeedsFeedback() { return status == Status.FIXED && getPendingCount() > 0; }
    public boolean isActive() { return status != Status.FIXED; }

    public String getCreatedByLabel() { return author != null ? author.getSignature() : createdBy; }

    public Long getId() { return id; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public String getTrackerUrl() { return trackerUrl; }
    public Status getStatus() { return status; }
    public String getFixNote() { return fixNote; }
    public Instant getFixedAt() { return fixedAt; }
    public AppUser getAuthor() { return author; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public List<BugClient> getClients() { return clients; }
    public boolean isDemo() { return demo; }
    public void setDemo(boolean demo) { this.demo = demo; }
    public void setFixedAt(Instant fixedAt) { this.fixedAt = fixedAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
