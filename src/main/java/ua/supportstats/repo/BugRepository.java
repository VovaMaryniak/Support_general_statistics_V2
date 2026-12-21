package ua.supportstats.repo;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import ua.supportstats.domain.Bug;

public interface BugRepository extends JpaRepository<Bug, Long> {
    List<Bug> findAllByOrderByUpdatedAtDescIdDesc();

    List<Bug> findByStatusNotOrderByTitle(Bug.Status status);

    boolean existsByTitleIgnoreCase(String title);

    java.util.Optional<Bug> findFirstByTitleIgnoreCase(String title);

    /** Скільки клієнтам ще треба повідомити про виправлені баги (для лічильника в меню). */
    @Query("select count(c) from BugClient c where c.bug.status = ua.supportstats.domain.Bug.Status.FIXED and c.notified = false")
    long countPendingFeedback();

    @Modifying
    @Query("delete from Bug b where b.demo = true")
    int deleteDemo();
}
