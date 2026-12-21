package ua.supportstats.repo;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import ua.supportstats.domain.BugClient;

public interface BugClientRepository extends JpaRepository<BugClient, Long> {
    List<BugClient> findByInteractionId(Long interactionId);

    boolean existsByBugIdAndInteractionId(Long bugId, Long interactionId);
}
