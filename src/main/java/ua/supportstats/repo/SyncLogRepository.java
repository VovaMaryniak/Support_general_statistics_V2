package ua.supportstats.repo;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import ua.supportstats.domain.Source;
import ua.supportstats.domain.SyncLog;

public interface SyncLogRepository extends JpaRepository<SyncLog, Long> {
    Optional<SyncLog> findFirstBySourceAndStatusAndWindowEndNotNullOrderByWindowEndDesc(Source source, SyncLog.Status status);

    Optional<SyncLog> findFirstBySourceOrderByStartedAtDesc(Source source);

    List<SyncLog> findTop50ByOrderByStartedAtDesc();

    /** Старі записи журналу (синхронізація щохвилини). Останній успішний запуск кожного джерела лишається: від нього рахується вікно. */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.transaction.annotation.Transactional
    @org.springframework.data.jpa.repository.Query(value = """
            DELETE FROM sync_log WHERE started_at < :before AND id NOT IN (
              SELECT DISTINCT ON (source) id FROM sync_log WHERE status = 'SUCCESS' AND window_end IS NOT NULL
              ORDER BY source, window_end DESC)""", nativeQuery = true)
    int deleteOlderThan(java.time.Instant before);
}
