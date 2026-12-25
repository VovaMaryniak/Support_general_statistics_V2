package ua.supportstats.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.persistence.*;

/** Шаблон відповіді на чати — спільний для всього відділу. Поля для заповнення пишуться у фігурних дужках: {Ім’я}. */
@Entity
@Table(name = "reply_templates")
public class ReplyTemplate {
    public static final Pattern FIELD = Pattern.compile("\\{([^{}\\n]{1,40})}");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(name = "group_name", nullable = false, length = 100)
    private String groupName = "";

    @Column(nullable = false, length = 4000)
    private String body;

    @Column(nullable = false)
    private boolean pinned;

    @Column(nullable = false)
    private int uses;

    @Column(name = "last_used_at")
    private Instant lastUsedAt;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "created_by_id")
    private AppUser author;

    @Column(name = "created_by", nullable = false, length = 200)
    private String createdBy = "";

    @Column(name = "updated_by", nullable = false, length = 200)
    private String updatedBy = "";

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected ReplyTemplate() {
    }

    public ReplyTemplate(AppUser author) {
        this.author = author;
        this.createdBy = author == null ? "" : author.getDisplayName();
    }

    public void update(String title, String groupName, String body, AppUser editor) {
        this.title = title;
        this.groupName = groupName;
        this.body = body;
        this.updatedBy = editor == null ? "" : editor.getDisplayName();
        this.updatedAt = Instant.now();
    }

    public void used() {
        uses++;
        lastUsedAt = Instant.now();
    }

    public void togglePin() {
        pinned = !pinned;
    }

    /** Поля для заповнення без повторів: «Ім’я», «Проблема»… */
    public List<String> getFields() {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        Matcher m = FIELD.matcher(body);
        while (m.find()) out.add(m.group(1).strip());
        return new ArrayList<>(out);
    }

    public String getAuthorLabel() {
        return author != null ? author.getDisplayName() : createdBy;
    }

    public boolean isOwnedBy(AppUser u) {
        return u != null && author != null && author.getId().equals(u.getId());
    }

    public Long getId() { return id; }
    public String getTitle() { return title; }
    public String getGroupName() { return groupName; }
    public String getBody() { return body; }
    public boolean isPinned() { return pinned; }
    public int getUses() { return uses; }
    public Instant getLastUsedAt() { return lastUsedAt; }
    public AppUser getAuthor() { return author; }
    public String getCreatedBy() { return createdBy; }
    public String getUpdatedBy() { return updatedBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
