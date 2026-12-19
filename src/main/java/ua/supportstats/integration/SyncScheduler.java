package ua.supportstats.integration;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.Source;
import ua.supportstats.domain.SyncLog;

/** Запускає увімкнені джерела кожні SYNC_INTERVAL_MINUTES. Помилка одного джерела не зупиняє інші. */
@Component
public class SyncScheduler {
    private final AppProperties props;
    private final JiraSyncService jira;
    private final BinotelSyncService binotel;
    private final ReentrantLock lock = new ReentrantLock();

    public SyncScheduler(AppProperties props, JiraSyncService jira, BinotelSyncService binotel) {
        this.props = props;
        this.jira = jira;
        this.binotel = binotel;
    }

    @Scheduled(initialDelayString = "PT30S", fixedDelayString = "PT${app.sync.interval-minutes:10}M")
    public void scheduled() {
        runEnabled();
    }

    public boolean isEnabled(Source source) {
        return switch (source) {
            case JIRA -> props.jira().enabled();
            case BINOTEL -> props.binotel().enabled();
            default -> false;
        };
    }

    public Map<Source, SyncLog> runEnabled() {
        Map<Source, SyncLog> result = new LinkedHashMap<>();
        if (!lock.tryLock()) return result; // попередній запуск ще триває
        try {
            if (isEnabled(Source.JIRA)) result.put(Source.JIRA, jira.sync());
            if (isEnabled(Source.BINOTEL)) result.put(Source.BINOTEL, binotel.sync());
        } finally {
            lock.unlock();
        }
        return result;
    }

    public SyncLog runOne(Source source) {
        lock.lock();
        try {
            return switch (source) {
                case JIRA -> jira.sync();
                case BINOTEL -> binotel.sync();
                default -> throw new IllegalArgumentException("Джерело не підтримує синхронізацію: " + source);
            };
        } finally {
            lock.unlock();
        }
    }
}
