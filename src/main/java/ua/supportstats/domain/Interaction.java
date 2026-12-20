package ua.supportstats.domain;

import java.time.Instant;

import jakarta.persistence.*;

/** Одне звернення клієнта з будь-якого каналу. Унікальність: (source, external_id). */
@Entity
@Table(name = "interactions")
public class Interaction {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Source source;

    @Column(name = "external_id", nullable = false, length = 200)
    private String externalId;

    @Column(nullable = false, length = 200)
    private String channel = "";

    @Column(name = "chat_id", nullable = false, length = 200)
    private String chatId = "";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 3)
    private Direction direction = Direction.IN;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "customer_name", nullable = false, length = 300)
    private String customerName = "";

    @Column(name = "customer_phone", nullable = false, length = 32)
    private String customerPhone = "";

    @Column(name = "customer_org", nullable = false, length = 300)
    private String customerOrg = "";

    @Column(name = "customer_position", nullable = false, length = 200)
    private String customerPosition = "";

    /** Ім'я менеджера як його передало джерело (або знімок імені, якщо користувача видалено). */
    @Column(nullable = false, length = 200)
    private String manager = "";

    /** Менеджер — користувач програми. Якщо задано, показується його поточне ПІБ. */
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "manager_id")
    private AppUser managerUser;

    @Column(nullable = false, columnDefinition = "text")
    private String question = "";

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id")
    private Category category;

    @Column(nullable = false, columnDefinition = "text")
    private String comment = "";

    @Column(nullable = false, length = 100)
    private String status = "";

    @Column(name = "duration_sec")
    private Integer durationSec;

    @Column(nullable = false, length = 500)
    private String url = "";

    @Column(name = "raw_text", nullable = false, columnDefinition = "text")
    private String rawText = "";

    /** Ключ розмови в джерелі (чат, тред листів); порожній для дзвінків і заявок. */
    @Column(name = "thread_key", nullable = false, length = 255)
    private String threadKey = "";

    @Column(name = "last_message_at")
    private Instant lastMessageAt;

    @Column(name = "synced_at", nullable = false, updatable = false)
    private Instant syncedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Interaction() {
    }

    public Interaction(Source source, String externalId, Instant createdAt) {
        this.source = source;
        this.externalId = externalId;
        this.createdAt = createdAt;
    }

    @PrePersist
    void onCreate() {
        syncedAt = updatedAt = Instant.now();
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    /** Чи бракує картки (питання/категорії) у прийнятого дзвінка. */
    public boolean isCardMissing() {
        return (source == Source.BINOTEL) && direction != Direction.OUT && CallStatus.ANSWERED.equals(status)
                && question.isBlank() && category == null;
    }

    /** Пропущений вхідний дзвінок: його ніхто не взяв, тож менеджера немає. */
    public boolean isMissedCall() {
        return source == Source.BINOTEL && direction != Direction.OUT && CallStatus.MISSED.equals(status);
    }

    public String getStatusLabel() {
        return source == Source.BINOTEL ? CallStatus.label(status) : status;
    }

    private static String nn(String v) {
        return v == null ? "" : v;
    }

    public Long getId() { return id; }
    public Source getSource() { return source; }
    public String getExternalId() { return externalId; }
    public String getChannel() { return channel; }
    public void setChannel(String v) { channel = nn(v); }
    public String getChatId() { return chatId; }
    public void setChatId(String v) { chatId = nn(v); }
    public Direction getDirection() { return direction; }
    public void setDirection(Direction v) { direction = v == null ? Direction.IN : v; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant v) { createdAt = v; }
    public String getCustomerName() { return customerName; }
    public void setCustomerName(String v) { customerName = nn(v); }
    public String getCustomerPhone() { return customerPhone; }
    public void setCustomerPhone(String v) { customerPhone = nn(v); }
    public String getCustomerOrg() { return customerOrg; }
    public void setCustomerOrg(String v) { customerOrg = nn(v); }
    public String getCustomerPosition() { return customerPosition; }
    public void setCustomerPosition(String v) { customerPosition = nn(v); }
    /** Ім'я менеджера для показу: поточне ПІБ користувача, інакше ім'я із джерела. */
    public String getManager() { return managerUser != null ? managerUser.getDisplayName() : manager; }
    /** Ім'я із джерела як є. */
    public String getManagerRaw() { return manager; }
    public AppUser getManagerUser() { return managerUser; }
    /** Ім'я із джерела; якщо воно змінилося — прив'язку до користувача буде визначено заново. */
    public void setManager(String v) {
        String n = nn(v);
        if (!n.equals(manager)) {
            manager = n;
            managerUser = null;
        }
    }
    /** Призначити менеджером користувача програми. */
    public void setManagerUser(AppUser u) {
        managerUser = u;
        manager = u == null ? "" : u.getDisplayName();
    }
    /** Прив'язати ім'я із джерела до користувача (саме ім'я не змінюється). */
    public void linkManager(AppUser u) { managerUser = u; }
    public String getQuestion() { return question; }
    public void setQuestion(String v) { question = nn(v); }
    public Category getCategory() { return category; }
    public void setCategory(Category v) { category = v; }
    public String getComment() { return comment; }
    public void setComment(String v) { comment = nn(v); }
    public String getStatus() { return status; }
    public void setStatus(String v) { status = nn(v); }
    public Integer getDurationSec() { return durationSec; }
    public void setDurationSec(Integer v) { durationSec = v; }
    public String getUrl() { return url; }
    public void setUrl(String v) { url = nn(v); }
    public String getRawText() { return rawText; }
    public void setRawText(String v) { rawText = nn(v); }
    public Instant getUpdatedAt() { return updatedAt; }
    public String getThreadKey() { return threadKey; }
    public void setThreadKey(String v) { threadKey = nn(v); }
    public Instant getLastMessageAt() { return lastMessageAt; }
    public void setLastMessageAt(Instant v) { lastMessageAt = v; }
}
