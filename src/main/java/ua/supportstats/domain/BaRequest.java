package ua.supportstats.domain;

import java.time.Instant;

import jakarta.persistence.*;

/** Запит від закладу на обговорення з бізнес-аналітиками. */
@Entity
@Table(name = "ba_requests")
public class BaRequest {
    public enum Status {
        NEW("Очікує обговорення з БА", "Очікує обговорення", "warn"),
        IN_REVIEW("На розгляді в БА", "На розгляді в БА", "blue"),
        REJECTED("Відхилено в результаті обговорення з БА", "Відхилено", "danger"),
        ACCEPTED("Прийнято в результаті обговорення з БА", "Прийнято", "ok");

        private final String label;
        private final String shortLabel;
        private final String css;

        Status(String label, String shortLabel, String css) {
            this.label = label;
            this.shortLabel = shortLabel;
            this.css = css;
        }

        public String getLabel() { return label; }
        /** Коротка назва для вкладок. */
        public String getShortLabel() { return shortLabel; }
        public String getCss() { return css; }
        /** Рішення за результатами обговорення з БА ухвалене. */
        public boolean isDecided() { return this == ACCEPTED || this == REJECTED; }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Автор запиту; null, якщо користувача видалено (ім'я лишається в managerName). */
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "manager_id")
    private AppUser manager;

    @Column(name = "manager_name", nullable = false, length = 200)
    private String managerName = "";

    @Column(nullable = false, length = 200)
    private String establishment = "";

    @Column(name = "contact_person", nullable = false, length = 200)
    private String contactPerson = "";

    @Column(nullable = false, columnDefinition = "text")
    private String text = "";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status = Status.NEW;

    @Column(name = "decision_comment", nullable = false, columnDefinition = "text")
    private String decisionComment = "";

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @Column(name = "decided_at")
    private Instant decidedAt;

    /** Дата, коли клієнт звернувся із запитом. */
    @Column(name = "request_date", nullable = false)
    private java.time.LocalDate requestDate = java.time.LocalDate.now();

    /** Телефон ініціатора запиту (лише цифри, як 380…). */
    @Column(name = "initiator_phone", nullable = false, length = 40)
    private String initiatorPhone = "";

    /** Менеджер, який отримав запит від клієнта (може відрізнятися від того, хто зафіксував). */
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "receiver_id")
    private AppUser receiver;

    @Column(name = "receiver_name", nullable = false, length = 200)
    private String receiverName = "";

    protected BaRequest() {
    }

    public BaRequest(AppUser manager) {
        this.manager = manager;
        this.managerName = manager.getDisplayName();
        this.receiver = manager;
        this.receiverName = manager.getDisplayName();
    }

    public java.time.LocalDate getRequestDate() { return requestDate; }
    public void setRequestDate(java.time.LocalDate d) { if (d != null) requestDate = d; }
    public String getInitiatorPhone() { return initiatorPhone; }
    public void setInitiatorPhone(String p) { initiatorPhone = p == null ? "" : p; }
    public AppUser getReceiver() { return receiver; }
    public String getReceiverName() { return receiver != null ? receiver.getDisplayName() : receiverName; }
    public void setReceiver(AppUser u) {
        receiver = u;
        receiverName = u == null ? "" : u.getDisplayName();
    }

    public Long getId() { return id; }
    public AppUser getManager() { return manager; }

    /** Ім'я менеджера, який зафіксував запит (актуальне або збережене, якщо користувача видалено). */
    public String getManagerName() { return manager != null ? manager.getDisplayName() : managerName; }

    public boolean isManagerDeleted() { return manager == null; }

    public boolean isOwnedBy(AppUser u) { return manager != null && u != null && manager.getId().equals(u.getId()); }
    public String getEstablishment() { return establishment; }
    public void setEstablishment(String v) { this.establishment = v == null ? "" : v.strip(); }
    public String getContactPerson() { return contactPerson; }
    public void setContactPerson(String v) { this.contactPerson = v == null ? "" : v.strip(); }
    public String getText() { return text; }
    public void setText(String v) { this.text = v == null ? "" : v.replace("\r\n", "\n").strip(); }
    public Status getStatus() { return status; }
    public String getDecisionComment() { return decisionComment; }
    public void setDecisionComment(String v) { this.decisionComment = v == null ? "" : v.replace("\r\n", "\n").strip(); }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getDecidedAt() { return decidedAt; }

    public void setStatus(Status s) {
        if (s == null || s == status) return;
        status = s;
        decidedAt = s.isDecided() ? Instant.now() : null;
    }

    public void touch() { updatedAt = Instant.now(); }

    /** Для імпорту з Excel: дата створення та рішення з файлу. */
    public void setCreatedAt(Instant t) { if (t != null) { createdAt = t; updatedAt = t; } }
    public void setDecidedAt(Instant t) { if (t != null && status.isDecided()) decidedAt = t; }
}
