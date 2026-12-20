package ua.supportstats.web;

import java.time.Instant;

import org.springframework.stereotype.Component;

import ua.supportstats.domain.Source;
import ua.supportstats.domain.SyncLog;
import ua.supportstats.integration.SyncScheduler;
import ua.supportstats.repo.SyncLogRepository;
import ua.supportstats.service.IntegrationState;

/** Стан підключення джерел для блоку «Джерела даних»: чи підключене API і коли востаннє надійшли дані. */
@Component
public class SourceStates {
    public record SourceState(Source source, boolean connected, boolean polled, Instant updatedAt, boolean error) {
    }

    private final SyncScheduler scheduler;
    private final SyncLogRepository logs;
    private final IntegrationState state;

    public SourceStates(SyncScheduler scheduler, SyncLogRepository logs, IntegrationState state) {
        this.scheduler = scheduler;
        this.logs = logs;
        this.state = state;
    }

    public SourceState of(Source s) {
        if (SyncScheduler.isPolled(s)) {
            SyncLog last = logs.findFirstBySourceOrderByStartedAtDesc(s).orElse(null);
            Instant at = last == null ? null : (last.getFinishedAt() != null ? last.getFinishedAt() : last.getStartedAt());
            return new SourceState(s, scheduler.isEnabled(s), true, at, last != null && last.getStatus() == SyncLog.Status.ERROR);
        }
        return new SourceState(s, scheduler.isEnabled(s), false, state.lastEvent(s.name().toLowerCase()).orElse(null), false);
    }
}
