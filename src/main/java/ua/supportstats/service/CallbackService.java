package ua.supportstats.service;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ua.supportstats.domain.CallStatus;
import ua.supportstats.domain.Direction;
import ua.supportstats.domain.Interaction;
import ua.supportstats.repo.InteractionRepository;

/**
 * Що сталося після пропущеного дзвінка: чи намагалися передзвонити клієнту (вихідні дзвінки Binotel
 * на той самий номер), чи додзвонилися, або чи клієнт додзвонився сам. Дані — з API Binotel.
 */
@Service
public class CallbackService {
    /** Скільки часу після пропущеного вважаємо передзвон відповіддю саме на нього. */
    static final Duration WINDOW = Duration.ofDays(3);

    public enum Outcome { REACHED, TRIED, CLIENT_CALLED, NONE }

    /**
     * @param attempts скільки разів телефонували клієнту
     * @param at       час успішного передзвону (або останньої спроби / дзвінка клієнта)
     * @param manager  хто передзвонював
     */
    public record Callback(Outcome outcome, int attempts, Instant at, String manager) {
        public String title() {
            return switch (outcome) {
                case REACHED -> "Передзвонили клієнту";
                case TRIED -> "Намагались додзвонитись" + (attempts > 1 ? " (" + attempts + (attempts < 5 ? " спроби)" : " спроб)") : "");
                case CLIENT_CALLED -> "Клієнт додзвонився сам";
                case NONE -> "Ще не передзвонювали";
            };
        }

        /** Одним рядком — для Excel. */
        public String text(java.util.function.Function<Instant, String> fmt) {
            String t = title();
            if (at != null) t += ": " + (manager.isEmpty() ? "" : manager + ", ") + fmt.apply(at);
            return t;
        }
    }

    private final InteractionRepository repo;

    public CallbackService(InteractionRepository repo) {
        this.repo = repo;
    }

    /** Для кожного пропущеного вхідного дзвінка зі списку — що було далі (ключ — id дзвінка). */
    @Transactional(readOnly = true)
    public Map<Long, Callback> of(Collection<Interaction> calls) {
        List<Interaction> missed = calls.stream().filter(Interaction::isMissedCall)
                .filter(i -> !i.getCustomerPhone().isBlank()).toList();
        Map<Long, Callback> res = new HashMap<>();
        calls.stream().filter(Interaction::isMissedCall).forEach(i -> res.put(i.getId(), new Callback(Outcome.NONE, 0, null, "")));
        if (missed.isEmpty()) return res;
        Set<String> phones = new HashSet<>();
        Instant from = Instant.MAX;
        for (Interaction m : missed) {
            phones.add(m.getCustomerPhone());
            if (m.getCreatedAt().isBefore(from)) from = m.getCreatedAt();
        }
        Map<String, List<Interaction>> byPhone = new HashMap<>();
        for (Interaction c : repo.findCallsByPhonesSince(phones, from)) {
            byPhone.computeIfAbsent(c.getCustomerPhone(), k -> new ArrayList<>()).add(c);
        }
        for (Interaction m : missed) {
            res.put(m.getId(), resolve(m, byPhone.getOrDefault(m.getCustomerPhone(), List.of())));
        }
        return res;
    }

    static Callback resolve(Interaction missed, List<Interaction> later) {
        Instant until = missed.getCreatedAt().plus(WINDOW);
        int attempts = 0;
        Interaction lastTry = null;
        for (Interaction c : later) {
            if (!c.getCreatedAt().isAfter(missed.getCreatedAt()) || c.getCreatedAt().isAfter(until)) continue;
            boolean answered = CallStatus.ANSWERED.equals(c.getStatus());
            if (c.getDirection() == Direction.OUT) {
                attempts++;
                lastTry = c;
                if (answered) return new Callback(Outcome.REACHED, attempts, c.getCreatedAt(), c.getManager());
            } else if (answered) {
                // клієнт додзвонився сам раніше, ніж ми до нього
                return new Callback(Outcome.CLIENT_CALLED, attempts, c.getCreatedAt(), c.getManager());
            }
        }
        return lastTry != null ? new Callback(Outcome.TRIED, attempts, lastTry.getCreatedAt(), lastTry.getManager())
                : new Callback(Outcome.NONE, 0, null, "");
    }
}
