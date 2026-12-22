package ua.supportstats.domain;

import java.time.Instant;

import jakarta.persistence.*;

/** Клієнт, який звертався з багом, і чи повідомили його про виправлення. */
@Entity
@Table(name = "bug_clients")
public class BugClient {
    /** Стан фідбеку клієнту про виправлення. */
    public enum FeedbackState {
        NONE("Ще не повідомляли", ""), NO_ANSWER("Не додзвонились", "danger"),
        WAITING("Очікуємо фідбек", "blue"), DONE("Фідбек надано", "ok");

        private final String label;
        private final String css;

        FeedbackState(String label, String css) {
            this.label = label;
            this.css = css;
        }

        public String getLabel() { return label; }
        public String getCss() { return css; }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "bug_id")
    private Bug bug;

    /** Звернення (дзвінок, чат, заявка), з якого клієнта додано, — якщо є. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "interaction_id")
    private Interaction interaction;

    @Column(name = "customer_org", nullable = false, length = 300)
    private String customerOrg = "";
    @Column(name = "customer_name", nullable = false, length = 200)
    private String customerName = "";
    @Column(name = "customer_position", nullable = false, length = 200)
    private String customerPosition = "";
    @Column(nullable = false, length = 40)
    private String phone = "";
    /** E-mail, Telegram, Viber тощо — куди повідомити. */
    @Column(nullable = false, length = 300)
    private String contact = "";
    /** Яким каналом клієнт звертався. */
    @Column(nullable = false, length = 60)
    private String channel = "";
    @Column(name = "reported_at", nullable = false)
    private Instant reportedAt = Instant.now();
    @Column(nullable = false, length = 1000)
    private String note = "";

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "added_by_id")
    private AppUser addedByUser;
    @Column(name = "added_by", nullable = false, length = 200)
    private String addedBy = "";
    @Column(name = "added_at", nullable = false)
    private Instant addedAt = Instant.now();

    @Column(nullable = false)
    private boolean notified;
    @Column(name = "notified_at")
    private Instant notifiedAt;
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "notified_by_id")
    private AppUser notifiedByUser;
    @Column(name = "notified_by", nullable = false, length = 200)
    private String notifiedBy = "";
    /** Як повідомили: телефоном, у Telegram, листом… */
    @Column(name = "notified_via", nullable = false, length = 60)
    private String notifiedVia = "";

    @Enumerated(EnumType.STRING)
    @Column(name = "feedback_state", nullable = false, length = 20)
    private FeedbackState feedbackState = FeedbackState.NONE;
    /** Скільки разів намагались додзвонитись. */
    @Column(nullable = false)
    private int attempts;
    @Column(name = "last_attempt_at")
    private Instant lastAttemptAt;
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "last_attempt_by_id")
    private AppUser lastAttemptByUser;
    @Column(name = "last_attempt_by", nullable = false, length = 200)
    private String lastAttemptBy = "";
    /** Коментар до стану: «передзвонити після 14:00», «надіслали в Viber» тощо. */
    @Column(name = "state_note", nullable = false, length = 500)
    private String stateNote = "";

    protected BugClient() {
    }

    public BugClient(Bug bug, AppUser addedBy) {
        this.bug = bug;
        this.addedByUser = addedBy;
        this.addedBy = addedBy == null ? "" : addedBy.getDisplayName();
    }

    public void setDetails(String org, String name, String position, String phone, String contact, String channel,
                           Instant reportedAt, String note) {
        this.customerOrg = org;
        this.customerName = name;
        this.customerPosition = position;
        this.phone = phone;
        this.contact = contact;
        this.channel = channel;
        if (reportedAt != null) this.reportedAt = reportedAt;
        this.note = note;
    }

    public void markNotified(AppUser by, String via) {
        feedbackState = FeedbackState.DONE;
        notified = true;
        notifiedAt = Instant.now();
        notifiedByUser = by;
        notifiedBy = by == null ? "" : by.getDisplayName();
        notifiedVia = via == null ? "" : via;
    }

    /** Не вдалося додзвонитись: +1 спроба. */
    public void markNoAnswer(AppUser by, String via, String note) {
        clearNotified();
        feedbackState = FeedbackState.NO_ANSWER;
        attempts++;
        attempt(by, via, note);
    }

    /** Повідомили (напр., написали в месенджер), чекаємо відповіді клієнта. */
    public void markWaiting(AppUser by, String via, String note) {
        clearNotified();
        feedbackState = FeedbackState.WAITING;
        attempt(by, via, note);
    }

    private void attempt(AppUser by, String via, String note) {
        lastAttemptAt = Instant.now();
        lastAttemptByUser = by;
        lastAttemptBy = by == null ? "" : by.getDisplayName();
        notifiedVia = via == null ? "" : via;
        stateNote = note == null ? "" : note;
    }

    public void unmarkNotified() {
        clearNotified();
        feedbackState = FeedbackState.NONE;
        attempts = 0;
        lastAttemptAt = null;
        lastAttemptByUser = null;
        lastAttemptBy = "";
        stateNote = "";
    }

    private void clearNotified() {
        notified = false;
        notifiedAt = null;
        notifiedByUser = null;
        notifiedBy = "";
        notifiedVia = "";
    }

    /** Як звертатися в повідомленні: ПІБ, або заклад. */
    public String getGreetingName() {
        return !customerName.isBlank() ? customerName : customerOrg;
    }

    public String getAddedByLabel() { return addedByUser != null ? addedByUser.getSignature() : addedBy; }
    public String getNotifiedByLabel() { return notifiedByUser != null ? notifiedByUser.getSignature() : notifiedBy; }
    public boolean isAddedBy(AppUser u) { return u != null && addedByUser != null && addedByUser.getId().equals(u.getId()); }

    public Long getId() { return id; }
    public Bug getBug() { return bug; }
    public Interaction getInteraction() { return interaction; }
    public void setInteraction(Interaction i) { this.interaction = i; }
    public String getCustomerOrg() { return customerOrg; }
    public String getCustomerName() { return customerName; }
    public String getCustomerPosition() { return customerPosition; }
    public String getPhone() { return phone; }
    public String getContact() { return contact; }
    public String getChannel() { return channel; }
    public Instant getReportedAt() { return reportedAt; }
    public String getNote() { return note; }
    public Instant getAddedAt() { return addedAt; }
    public boolean isNotified() { return notified; }
    public FeedbackState getFeedbackState() { return notified ? FeedbackState.DONE : feedbackState; }
    public int getAttempts() { return attempts; }
    public Instant getLastAttemptAt() { return lastAttemptAt; }
    public String getLastAttemptByLabel() { return lastAttemptByUser != null ? lastAttemptByUser.getSignature() : lastAttemptBy; }
    public String getStateNote() { return stateNote; }
    public void setLastAttemptAt(Instant at) { this.lastAttemptAt = at; }
    /** «1 спроба», «2 спроби», «5 спроб». */
    public String getAttemptsText() {
        int n = attempts % 100, d = attempts % 10;
        String w = n >= 11 && n <= 14 ? "спроб" : d == 1 ? "спроба" : d >= 2 && d <= 4 ? "спроби" : "спроб";
        return attempts + " " + w;
    }
    public Instant getNotifiedAt() { return notifiedAt; }
    public String getNotifiedVia() { return notifiedVia; }
    public void setNotifiedAt(Instant at) { this.notifiedAt = at; }
}
