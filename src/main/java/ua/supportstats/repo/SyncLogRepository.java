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
}
