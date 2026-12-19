package ua.supportstats.domain;

import java.time.Instant;

import jakarta.persistence.*;

/** Побажання щодо покращень (наповнюється на етапі 5). */
@Entity
@Table(name = "improvement_ideas")
public class ImprovementIdea {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "interaction_id")
    private Interaction interaction;

    @Column(nullable = false, length = 20)
    private String kind = "";

    @Column(nullable = false, columnDefinition = "text")
    private String summary = "";

    @Column(name = "product_area", nullable = false, length = 200)
    private String productArea = "";

    @Column(name = "source_text", nullable = false, columnDefinition = "text")
    private String sourceText = "";

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected ImprovementIdea() {
    }

    public Long getId() { return id; }
}
