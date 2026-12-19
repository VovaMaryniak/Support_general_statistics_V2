package ua.supportstats.domain;

import java.time.Instant;

import jakarta.persistence.*;

/** Менеджер, відповідальний за напрямок звернень (джерело). Менша позиція — вищий пріоритет. */
@Entity
@Table(name = "direction_members")
public class DirectionMember {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Source source;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "user_id")
    private AppUser user;

    @Column(nullable = false)
    private int position;

    @Column(name = "created_by", nullable = false, length = 200)
    private String createdBy = "";

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected DirectionMember() {
    }

    public DirectionMember(Source source, AppUser user, int position, String createdBy) {
        this.source = source;
        this.user = user;
        this.position = position;
        this.createdBy = createdBy == null ? "" : createdBy;
    }

    public Long getId() { return id; }
    public Source getSource() { return source; }
    public AppUser getUser() { return user; }
    public int getPosition() { return position; }
    public void setPosition(int v) { position = v; }
    public String getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
}
