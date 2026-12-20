package ua.supportstats.integration;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.Source;
import ua.supportstats.domain.SyncLog;

/**
 * Запускає увімкнені джерела з опитуванням (Jira, Binotel, Outlook, Telegram) кожні SYNC_INTERVAL_MINUTES (типово щохвилини).
 * Помилка одного джерела не зупиняє інші. Viber і WhatsApp надсилають повідомлення самі (вебхуки).
 */
@Component
public class SyncScheduler {
    public static final List<Source> POLLED = List.of(Source.JIRA, Source.BINOTEL, Source.OUTLOOK, Source.TELEGRAM);

    private final AppProperties props;
    private final JiraSyncService jira;
    private final BinotelSyncService binotel;
    private final OutlookSyncService outlook;
    private final TelegramSyncService telegram;
    private final ViberService viber;
    private final WhatsAppService whatsapp;
    private final ReentrantLock lock = new ReentrantLock();
    private ua.supportstats.repo.SyncLogRepository logRepo;

    @org.springframework.beans.factory.annotation.Autowired
    void setLogRepo(ua.supportstats.repo.SyncLogRepository r) {
        this.logRepo = r;
    }

    public SyncScheduler(AppProperties props, JiraSyncService jira, BinotelSyncService binotel,
                         OutlookSyncService outlook, TelegramSyncService telegram,
                         ViberService viber, WhatsAppService whatsapp) {
        this.props = props;
        this.jira = jira;
        this.binotel = binotel;
        this.outlook = outlook;
        this.telegram = telegram;
        this.viber = viber;
        this.whatsapp = whatsapp;
    }

    @Scheduled(initialDelayString = "PT30S", fixedDelayString = "PT${app.sync.interval-minutes:1}M")
    public void scheduled() {
        runEnabled();
    }

    /** Щоночі чистимо журнал синхронізацій старший за 7 днів. */
    @Scheduled(cron = "0 17 3 * * *", zone = "Europe/Kyiv")
    public void cleanupLog() {
        int n = logRepo.deleteOlderThan(java.time.Instant.now().minus(java.time.Duration.ofDays(7)));
        if (n > 0) org.slf4j.LoggerFactory.getLogger(SyncScheduler.class).info("Журнал синхронізацій: видалено {} старих записів", n);
    }

    public boolean isEnabled(Source source) {
        return switch (source) {
            case JIRA -> props.jira().enabled();
            case BINOTEL -> props.binotel().enabled();
            case OUTLOOK -> props.outlook().enabled();
            case TELEGRAM -> props.telegram().enabled();
            case VIBER -> viber.isEnabled();
            case WHATSAPP -> whatsapp.isEnabled();
            default -> false;
        };
    }

    public static boolean isPolled(Source source) {
        return POLLED.contains(source);
    }

    public Map<Source, SyncLog> runEnabled() {
        Map<Source, SyncLog> result = new LinkedHashMap<>();
        if (!lock.tryLock()) return result; // попередній запуск ще триває
        try {
            for (Source s : POLLED) {
                if (isEnabled(s)) result.put(s, run(s));
            }
        } finally {
            lock.unlock();
        }
        return result;
    }

    public SyncLog runOne(Source source) {
        lock.lock();
        try {
            return run(source);
        } finally {
            lock.unlock();
        }
    }

    private SyncLog run(Source source) {
        return switch (source) {
            case JIRA -> jira.sync();
            case BINOTEL -> binotel.sync();
            case OUTLOOK -> outlook.sync();
            case TELEGRAM -> telegram.sync();
            default -> throw new IllegalArgumentException("Джерело не підтримує синхронізацію: " + source);
        };
    }
}
