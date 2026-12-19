package ua.supportstats.repo;

import java.time.Instant;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ua.supportstats.domain.Absence;

public interface AbsenceRepository extends JpaRepository<Absence, Long> {
    /** Записи, що перетинаються з [from, to). */
    @Query("select a from Absence a where a.startAt < :to and a.endAt > :from order by a.startAt desc, a.id desc")
    List<Absence> overlapping(Instant from, Instant to);

    @Query("""
            select a from Absence a where a.user.id = :userId and a.startAt < :to and a.endAt > :from
            order by a.startAt desc, a.id desc""")
    List<Absence> overlappingForUser(Long userId, Instant from, Instant to);
}
