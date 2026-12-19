package ua.supportstats.domain;

import java.time.Instant;

import jakarta.persistence.*;

/** Запит від закладу на обговорення з бізнес-аналітиками. */
@Entity
@Table(name = "ba_requests")
public class BaRequest {
    public enum Status {
        NEW("На розгляді", ""), ACCEPTED("Прийнято", "ok"), REJECTED("Відхилено", "danger");

        private final String label;
        private final String css;

        Status(String label, String css) {
            this.label = label;
            this.css = css;
        }

        public String getLabel() { return label; }
        public String getCss() { return css; }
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

    protected BaRequest() {
    }

    public BaRequest(AppUser manager) {
        this.manager = manager;
        this.managerName = manager.getDisplayName();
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
        decidedAt = s == Status.NEW ? null : Instant.now();
    }

    public void touch() { updatedAt = Instant.now(); }

    /** Для імпорту з Excel: дата створення та рішення з файлу. */
    public void setCreatedAt(Instant t) { if (t != null) { createdAt = t; updatedAt = t; } }
    public void setDecidedAt(Instant t) { if (t != null && status != Status.NEW) decidedAt = t; }
}
