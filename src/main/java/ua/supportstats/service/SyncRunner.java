package ua.supportstats.service;

import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.Source;
import ua.supportstats.domain.SyncLog;
import ua.supportstats.repo.SyncLogRepository;

/** Інкрементальне вікно синхронізації та запис кожного запуску в sync_log. */
@Service
public class SyncRunner {

    @FunctionalInterface
    public interface Job {
        void run(Instant windowStart, Instant windowEnd, SyncLog log) throws Exception;
    }

    private static final Logger log = LoggerFactory.getLogger(SyncRunner.class);

    private final SyncLogRepository logs;
    private final AppProperties props;

    public SyncRunner(SyncLogRepository logs, AppProperties props) {
        this.logs = logs;
        this.props = props;
    }

    public Instant[] window(Source source) {
        Instant now = Instant.now();
        Instant start = logs.findFirstBySourceAndStatusAndWindowEndNotNullOrderByWindowEndDesc(source, SyncLog.Status.SUCCESS)
                .map(l -> l.getWindowEnd().minus(Duration.ofMinutes(props.sync().overlapMinutes())))
                .orElse(now.minus(Duration.ofDays(props.sync().initialDays())));
        return new Instant[]{start, now};
    }

    public SyncLog run(Source source, Job job) {
        Instant[] w = window(source);
        SyncLog entry = logs.save(new SyncLog(source, w[0], w[1]));
        try {
            job.run(w[0], w[1], entry);
            entry.setStatus(SyncLog.Status.SUCCESS);
            log.info("Синхронізація {}: нових {}, оновлених {}", source, entry.getCreatedCount(), entry.getUpdatedCount());
        } catch (Exception e) {
            entry.setStatus(SyncLog.Status.ERROR);
            String msg = e.getClass().getSimpleName() + ": " + e.getMessage();
            entry.setError(msg.length() > 5000 ? msg.substring(0, 5000) : msg);
            log.error("Синхронізація {} завершилась помилкою", source, e);
        } finally {
            entry.setFinishedAt(Instant.now());
            logs.save(entry);
        }
        return entry;
    }
}
