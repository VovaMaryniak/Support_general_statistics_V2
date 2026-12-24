package ua.supportstats.repo;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ua.supportstats.domain.Note;

public interface NoteRepository extends JpaRepository<Note, Long> {
    List<Note> findByOwnerId(long ownerId);

    Optional<Note> findByIdAndOwnerId(long id, long ownerId);

    @Query("select count(n) from Note n where n.owner.id = ?1 and n.done = false and n.remindAt is not null and n.remindAt <= ?2")
    long countDue(long ownerId, Instant now);

    /** Нагадування, час яких настав і сповіщення про які ще не показували. */
    @Query("select n from Note n where n.owner.id = ?1 and n.done = false and n.remindAt is not null and n.remindAt <= ?2 "
            + "and (n.notifiedAt is null or n.notifiedAt < n.remindAt) order by n.remindAt")
    List<Note> findToNotify(long ownerId, Instant now);
}
