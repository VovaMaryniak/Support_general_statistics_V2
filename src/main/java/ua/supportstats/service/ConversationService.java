package ua.supportstats.service;

import java.time.Duration;
import java.time.Instant;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.Direction;
import ua.supportstats.domain.Interaction;
import ua.supportstats.domain.Source;
import ua.supportstats.repo.InteractionRepository;

/**
 * Перетворює потік повідомлень (месенджери, пошта) на звернення:
 * одна розмова = одне звернення. Нове звернення в тому самому чаті починається,
 * якщо від останнього повідомлення минуло більше за CHAT_NEW_INTERACTION_GAP_HOURS.
 */
@Service
public class ConversationService {
    private static final int MAX_LOG = 6000;

    /**
     * @param threadKey  стабільний ключ розмови в джерелі (id чату, conversationId листа)
     * @param channel    канал для статистики («Telegram», «Пошта» …)
     * @param chatTitle  назва чату / скриньки — показується в списку
     * @param fromStaff  повідомлення від нашого співробітника (не відкриває нове звернення)
     */
    public record Message(Source source, String threadKey, String channel, String chatTitle, Instant at,
                          String senderName, String senderPhone, String subject, String text,
                          boolean fromStaff, String url) {
    }

    private final InteractionRepository repo;
    private final InteractionService interactions;
    private final Duration chatGap;

    public ConversationService(InteractionRepository repo, InteractionService interactions, AppProperties props) {
        this.repo = repo;
        this.interactions = interactions;
        this.chatGap = Duration.ofHours(props.sync().chatGapHours());
    }

    public Duration chatGap() {
        return chatGap;
    }

    /**
     * Записує повідомлення.
     *
     * @param gap пауза, після якої починається нове звернення; null — уся розмова завжди одне звернення
     * @return true, якщо створено нове звернення
     */
    @Transactional
    public boolean record(Message m, Duration gap) {
        var latest = repo.findFirstBySourceAndThreadKeyOrderByCreatedAtDesc(m.source(), m.threadKey());
        if (latest.isPresent()) {
            Interaction it = latest.get();
            Instant last = it.getLastMessageAt() != null ? it.getLastMessageAt() : it.getCreatedAt();
            boolean sameConversation = gap == null || !m.at().isAfter(last.plus(gap));
            if (sameConversation) {
                if (!m.at().isAfter(last)) return false; // вже бачили (повтор вебхука / перекриття вікна)
                it.setLastMessageAt(m.at());
                if (m.fromStaff()) {
                    if (it.getManager().isBlank()) {
                        it.setManager(m.senderName());
                        interactions.linkManager(it);
                    }
                } else {
                    if (it.getCustomerName().isBlank()) it.setCustomerName(m.senderName());
                    append(it, m);
                }
                return false;
            }
        }
        if (m.fromStaff()) return false; // наше повідомлення не є зверненням клієнта

        String externalId = cut(m.threadKey(), 180) + ":" + m.at().getEpochSecond();
        var result = interactions.upsert(m.source(), externalId, m.at(), it -> {
            it.setThreadKey(m.threadKey());
            it.setChannel(m.channel());
            it.setChatId(cut(m.chatTitle(), 200));
            it.setDirection(Direction.IN);
            it.setUrl(cut(m.url(), 500));
            if (it.getLastMessageAt() == null) it.setLastMessageAt(m.at());
        }, it -> {
            it.setCustomerName(cut(m.senderName(), 200));
            it.setCustomerPhone(m.senderPhone());
            if (m.subject() != null && !m.subject().isBlank()) it.setRawText("Тема: " + m.subject().strip());
            append(it, m);
        }, true);
        return result.created();
    }

    private static void append(Interaction it, Message m) {
        String line = (m.text() == null ? "" : m.text().strip());
        if (line.isEmpty()) return;
        String raw = it.getRawText().isEmpty() ? line : it.getRawText() + "\n— " + line;
        it.setRawText(raw.length() > MAX_LOG ? raw.substring(0, MAX_LOG) + "…" : raw);
    }

    static String cut(String v, int max) {
        if (v == null) return "";
        return v.length() > max ? v.substring(0, max) : v;
    }
}
