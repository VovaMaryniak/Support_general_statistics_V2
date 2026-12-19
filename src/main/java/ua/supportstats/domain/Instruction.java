package ua.supportstats.domain;

import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.*;

/** Інструкція для користувачів МІС. */
@Entity
@Table(name = "instructions")
public class Instruction {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 300)
    private String title;

    @Column(nullable = false, length = 2000)
    private String url;

    /** Відповідальний за інструкцію; показується його поточне ПІБ. */
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "responsible_id")
    private AppUser responsible;

    /** Ім'я відповідального текстом — лишається, якщо користувача видалять. */
    @Column(name = "responsible_name", nullable = false, length = 200)
    private String responsibleName = "";

    @Column(name = "edited_on", nullable = false)
    private LocalDate editedOn;

    @Column(name = "esoz_requirements", nullable = false, length = 2000)
    private String esozRequirements = "";

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "created_by_id")
    private AppUser author;

    @Column(name = "created_by", nullable = false, length = 200)
    private String createdBy = "";

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected Instruction() {
    }

    public Instruction(AppUser author) {
        this.author = author;
        this.createdBy = author == null ? "" : author.getDisplayName();
    }

    public void update(String title, String url, AppUser responsible, LocalDate editedOn, String esozRequirements) {
        this.title = title;
        this.url = url;
        this.responsible = responsible;
        this.responsibleName = responsible == null ? "" : responsible.getDisplayName();
        this.editedOn = editedOn;
        this.esozRequirements = esozRequirements;
        this.updatedAt = Instant.now();
    }

    /** Поточне ПІБ відповідального (або збережене ім'я, якщо користувача видалено). */
    public String getResponsibleLabel() {
        return responsible != null ? responsible.getDisplayName() : responsibleName;
    }

    /** Домен посилання для підказки: «docs.google.com». */
    public String getHost() {
        try {
            String h = java.net.URI.create(url).getHost();
            return h == null ? url : h.replaceFirst("^www\\.", "");
        } catch (IllegalArgumentException e) {
            return url;
        }
    }

    public String getCreatedByLabel() {
        return author != null ? author.getSignature() : createdBy;
    }

    public Long getId() { return id; }
    public String getTitle() { return title; }
    public String getUrl() { return url; }
    public AppUser getResponsible() { return responsible; }
    public LocalDate getEditedOn() { return editedOn; }
    public String getEsozRequirements() { return esozRequirements; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
