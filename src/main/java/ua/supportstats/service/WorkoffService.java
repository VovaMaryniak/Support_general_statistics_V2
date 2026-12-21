package ua.supportstats.service;

import java.text.Collator;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.Workoff;
import ua.supportstats.repo.AppUserRepository;
import ua.supportstats.repo.WorkoffRepository;

/**
 * Облік відпрацювань і напрацювань менеджерів технічної підтримки. Керівник відділу фіксує, скільки годин
 * менеджер має відпрацювати і скільки відпрацював (залишок = борг − відпрацьоване), а також скільки годин
 * менеджер напрацював понад графік і скільки з них використав (залишок = напрацьоване − використане).
 */
@Service
public class WorkoffService {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    static final int MAX_MINUTES = 200 * 60;

    /** Підсумок по менеджеру (хвилини). */
    public record Balance(AppUser user, int owed, int worked, LocalDate lastWorked, int earned, int used, LocalDate lastEarned) {
        public Balance(AppUser user, int owed, int worked, LocalDate lastWorked) {
            this(user, owed, worked, lastWorked, 0, 0, null);
        }
        /** Напрацьовані години, які ще можна використати. */
        public int available() { return Math.max(0, earned - used); }
        public boolean hasOvertime() { return available() > 0; }
        public int usedPercent() { return earned == 0 ? 0 : (int) Math.min(100, Math.round(used * 100.0 / earned)); }
        public String availableText() { return hm(available()); }
        public String earnedText() { return hm(earned); }
        public String usedText() { return hm(used); }
        public String lastEarnedText() { return lastEarned == null ? null : DATE.format(lastEarned); }
        public int remaining() { return Math.max(0, owed - worked); }
        /** Відпрацьовано більше, ніж було потрібно. */
        public int extra() { return Math.max(0, worked - owed); }
        public boolean hasDebt() { return remaining() > 0; }
        public int percent() { return owed == 0 ? 0 : (int) Math.min(100, Math.round(worked * 100.0 / owed)); }
        public String remainingText() { return hm(remaining()); }
        public String owedText() { return hm(owed); }
        public String workedText() { return hm(worked); }
        public String extraText() { return hm(extra()); }
        public String lastWorkedText() { return lastWorked == null ? null : DATE.format(lastWorked); }
    }

    private final WorkoffRepository repo;
    private final AppUserRepository users;

    public WorkoffService(WorkoffRepository repo, AppUserRepository users) {
        this.repo = repo;
        this.users = users;
    }

    @Transactional
    public Workoff create(long userId, Workoff.Kind kind, LocalDate date, int hours, int minutes, String comment, AppUser author) {
        AppUser u = users.findById(userId).orElseThrow(() -> new IllegalArgumentException("Оберіть менеджера"));
        if (kind == null) throw new IllegalArgumentException("Оберіть тип запису");
        if (date == null) throw new IllegalArgumentException("Вкажіть дату");
        if (hours < 0 || minutes < 0 || minutes > 59) throw new IllegalArgumentException("Невірна кількість часу: хвилини мають бути від 0 до 59");
        int total = hours * 60 + minutes;
        if (total <= 0) throw new IllegalArgumentException("Вкажіть кількість часу");
        if (total > MAX_MINUTES) throw new IllegalArgumentException("Забагато часу в одному записі (до 200 год)");
        if (date.isAfter(LocalDate.now().plusYears(1)) || date.isBefore(LocalDate.of(2000, 1, 1)))
            throw new IllegalArgumentException("Невірна дата");
        String c = comment == null ? "" : comment.strip();
        if (c.length() > 500) throw new IllegalArgumentException("Коментар задовгий (до 500 символів)");
        return repo.save(new Workoff(u, kind, date, total, c, author));
    }

    @Transactional
    public Workoff delete(long id) {
        Workoff w = repo.findById(id).orElseThrow(() -> new IllegalArgumentException("Запис не знайдено"));
        repo.delete(w);
        return w;
    }

    @Transactional(readOnly = true)
    public List<Workoff> list(Long userId) {
        return userId == null ? repo.findAllByOrderByDateDescIdDesc() : repo.findByUserIdOrderByDateDescIdDesc(userId);
    }

    /** Записи одного підрозділу: «workoff» або «overtime». */
    @Transactional(readOnly = true)
    public List<Workoff> list(Long userId, String section) {
        return list(userId).stream().filter(w -> w.getKind().getSection().equals(section)).toList();
    }

    /** Підсумки для «Напрацювання менеджерів»: спершу ті, у кого більше невикористаних годин. */
    @Transactional(readOnly = true)
    public List<Balance> overtimeBalances() {
        Collator uk = Collator.getInstance(Locale.of("uk", "UA"));
        return balances().stream()
                .sorted(Comparator.comparing((Balance b) -> -b.available())
                        .thenComparing(b -> b.user().getDisplayName(), uk))
                .toList();
    }

    /**
     * Підсумки: усі активні менеджери технічної підтримки, а також будь-хто з записами.
     * Спершу ті, хто має години до відпрацювання (більший залишок — вище).
     */
    @Transactional(readOnly = true)
    public List<Balance> balances() {
        Map<Long, int[]> sums = new HashMap<>();
        Map<Long, LocalDate> last = new HashMap<>();
        Map<Long, LocalDate> lastEarned = new HashMap<>();
        Map<Long, AppUser> people = new LinkedHashMap<>();
        for (AppUser u : users.findAllByOrderByUsername()) {
            if (u.isEnabled() && u.getRole() == AppUser.Role.USER) people.put(u.getId(), u);
        }
        for (Workoff w : repo.findAll()) {
            people.putIfAbsent(w.getUser().getId(), w.getUser());
            int[] s = sums.computeIfAbsent(w.getUser().getId(), k -> new int[4]);
            switch (w.getKind()) {
                case OWED -> s[0] += w.getMinutes();
                case WORKED -> {
                    s[1] += w.getMinutes();
                    last.merge(w.getUser().getId(), w.getDate(), (a, b) -> a.isAfter(b) ? a : b);
                }
                case EARNED -> {
                    s[2] += w.getMinutes();
                    lastEarned.merge(w.getUser().getId(), w.getDate(), (a, b) -> a.isAfter(b) ? a : b);
                }
                case USED -> s[3] += w.getMinutes();
            }
        }
        Collator uk = Collator.getInstance(Locale.of("uk", "UA"));
        return people.values().stream()
                .map(u -> {
                    int[] s = sums.getOrDefault(u.getId(), new int[4]);
                    return new Balance(u, s[0], s[1], last.get(u.getId()), s[2], s[3], lastEarned.get(u.getId()));
                })
                .sorted(Comparator.comparing((Balance b) -> -b.remaining())
                        .thenComparing(b -> b.user().getDisplayName(), uk))
                .toList();
    }

    @Transactional(readOnly = true)
    public Optional<Balance> balanceOf(AppUser user) {
        if (user == null) return Optional.empty();
        return balances().stream().filter(b -> b.user().getId().equals(user.getId())).findFirst();
    }

    public static String hm(int totalMinutes) {
        int h = totalMinutes / 60;
        int m = totalMinutes % 60;
        if (h == 0) return m + " хв";
        return m == 0 ? h + " год" : h + " год " + m + " хв";
    }
}
