package ua.supportstats.service;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ua.supportstats.domain.Absence;
import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.DirectionMember;
import ua.supportstats.domain.Interaction;
import ua.supportstats.domain.Source;
import ua.supportstats.repo.AppUserRepository;
import ua.supportstats.repo.DirectionMemberRepository;

/**
 * Напрямки звернень: керівник відділу призначає відповідальних менеджерів за Outlook і Jira.
 * Новим зверненням без менеджера можна автоматично призначати відповідального:
 * за порядком (основний, далі заміна) або по черзі; відсутні менеджери пропускаються.
 */
@Service
public class DirectionService {
    public static final List<Source> DIRECTIONS = List.of(Source.OUTLOOK, Source.JIRA);

    public enum Mode {
        ORDER("За порядком: основний, за його відсутності — наступний у списку"),
        ROUND_ROBIN("По черзі між доступними менеджерами");

        private final String label;

        Mode(String label) {
            this.label = label;
        }

        public String getLabel() { return label; }
    }

    /** Відповідальний у списку + чи він зараз відсутній. */
    public record Member(DirectionMember member, Absence absence) {
        public boolean isAvailable() { return absence == null; }
    }

    /** Стан напрямку для сторінки. */
    public record Direction(Source source, String description, List<Member> members, boolean autoAssign, Mode mode,
                            AppUser next, long last30, long unassigned30, List<AppUser> candidates) {
    }

    private final DirectionMemberRepository repo;
    private final AppUserRepository users;
    private final AbsenceService absences;
    private final IntegrationState state;
    private final JdbcTemplate jdbc;

    public DirectionService(DirectionMemberRepository repo, AppUserRepository users, AbsenceService absences,
                            IntegrationState state, JdbcTemplate jdbc) {
        this.repo = repo;
        this.users = users;
        this.absences = absences;
        this.state = state;
        this.jdbc = jdbc;
    }

    public static boolean isDirection(Source s) {
        return DIRECTIONS.contains(s);
    }

    @Transactional(readOnly = true)
    public List<Direction> all() {
        Map<Long, Absence> absent = absences.currentByUser();
        Instant since = Instant.now().minus(Duration.ofDays(30));
        List<Direction> result = new ArrayList<>();
        for (Source s : DIRECTIONS) {
            List<DirectionMember> list = repo.findBySourceOrderByPositionAscIdAsc(s);
            List<Member> members = list.stream().map(m -> new Member(m, absent.get(m.getUser().getId()))).toList();
            Set<Long> inList = new HashSet<>();
            list.forEach(m -> inList.add(m.getUser().getId()));
            List<AppUser> candidates = absences.managers().stream().filter(u -> !inList.contains(u.getId())).toList();
            Long total = jdbc.queryForObject("SELECT count(*) FROM interactions WHERE source = ? AND created_at >= ?",
                    Long.class, s.name(), java.sql.Timestamp.from(since));
            Long unassigned = jdbc.queryForObject(
                    "SELECT count(*) FROM interactions WHERE source = ? AND created_at >= ? AND manager_id IS NULL AND manager = ''",
                    Long.class, s.name(), java.sql.Timestamp.from(since));
            result.add(new Direction(s, description(s), members, isAutoAssign(s), mode(s), peekNext(s, absent),
                    total == null ? 0 : total, unassigned == null ? 0 : unassigned, candidates));
        }
        return result;
    }

    /** Напрямки, за які відповідає користувач. */
    @Transactional(readOnly = true)
    public List<Source> directionsOf(AppUser u) {
        if (u == null) return List.of();
        return repo.findByUserId(u.getId()).stream().map(DirectionMember::getSource).distinct()
                .sorted(Comparator.comparingInt(DIRECTIONS::indexOf)).toList();
    }

    @Transactional
    public AppUser add(Source s, long userId, AppUser author) {
        check(s);
        AppUser u = users.findById(userId).orElseThrow(() -> new IllegalArgumentException("Менеджера не знайдено"));
        if (!u.isEnabled()) throw new IllegalArgumentException("Доступ цього користувача вимкнено");
        if (repo.findBySourceAndUserId(s, userId).isPresent()) {
            throw new IllegalArgumentException(u.getDisplayName() + " вже відповідає за напрямок «" + s.getLabel() + "»");
        }
        int pos = repo.findBySourceOrderByPositionAscIdAsc(s).stream().mapToInt(DirectionMember::getPosition).max().orElse(-1) + 1;
        repo.save(new DirectionMember(s, u, pos, author));
        return u;
    }

    @Transactional
    public AppUser remove(long memberId) {
        DirectionMember m = repo.findById(memberId).orElseThrow(() -> new IllegalArgumentException("Запис не знайдено"));
        repo.delete(m);
        renumber(m.getSource());
        return m.getUser();
    }

    /** Зсуває менеджера вгору (-1) або вниз (+1) у списку пріоритету. */
    @Transactional
    public void move(long memberId, int delta) {
        DirectionMember m = repo.findById(memberId).orElseThrow(() -> new IllegalArgumentException("Запис не знайдено"));
        List<DirectionMember> list = new ArrayList<>(repo.findBySourceOrderByPositionAscIdAsc(m.getSource()));
        int i = list.indexOf(m);
        int j = i + Integer.signum(delta);
        if (i < 0 || j < 0 || j >= list.size()) return;
        Collections.swap(list, i, j);
        for (int k = 0; k < list.size(); k++) list.get(k).setPosition(k);
    }

    public void settings(Source s, boolean autoAssign, Mode mode) {
        check(s);
        state.put(key(s, "auto"), Boolean.toString(autoAssign));
        state.put(key(s, "mode"), (mode == null ? Mode.ORDER : mode).name());
    }

    public boolean isAutoAssign(Source s) {
        return state.get(key(s, "auto")).map(Boolean::parseBoolean).orElse(false);
    }

    public Mode mode(Source s) {
        return state.get(key(s, "mode")).map(v -> {
            try {
                return Mode.valueOf(v);
            } catch (IllegalArgumentException e) {
                return Mode.ORDER;
            }
        }).orElse(Mode.ORDER);
    }

    /**
     * Викликається при створенні звернення: якщо для напрямку увімкнено автопризначення
     * і менеджера ще немає — підставляє відповідального.
     */
    public void assignIfNeeded(Interaction it) {
        if (!isDirection(it.getSource()) || !it.getManager().isBlank() || !isAutoAssign(it.getSource())) return;
        AppUser u = pick(it.getSource(), absences.currentByUser(), true);
        if (u != null) it.setManagerUser(u);
    }

    private AppUser peekNext(Source s, Map<Long, Absence> absent) {
        return pick(s, absent, false);
    }

    /** Обирає відповідального серед доступних; якщо доступних немає — першого у списку. */
    private synchronized AppUser pick(Source s, Map<Long, Absence> absent, boolean advance) {
        List<AppUser> list = repo.findBySourceOrderByPositionAscIdAsc(s).stream().map(DirectionMember::getUser)
                .filter(AppUser::isEnabled).toList();
        if (list.isEmpty()) return null;
        List<AppUser> available = list.stream().filter(u -> !absent.containsKey(u.getId())).toList();
        List<AppUser> pool = available.isEmpty() ? list : available;
        if (mode(s) == Mode.ORDER) return pool.getFirst();
        long last = state.get(key(s, "last")).map(Long::parseLong).orElse(-1L);
        int lastIdx = -1;
        for (int i = 0; i < list.size(); i++) if (list.get(i).getId() == last) lastIdx = i;
        AppUser chosen = pool.getFirst();
        for (int k = 1; k <= list.size(); k++) { // наступний після останнього призначеного, хто доступний
            AppUser cand = list.get((lastIdx + k + list.size()) % list.size());
            if (pool.contains(cand)) {
                chosen = cand;
                break;
            }
        }
        if (advance) state.put(key(s, "last"), chosen.getId().toString());
        return chosen;
    }

    private void renumber(Source s) {
        List<DirectionMember> list = repo.findBySourceOrderByPositionAscIdAsc(s);
        for (int k = 0; k < list.size(); k++) list.get(k).setPosition(k);
    }

    private static void check(Source s) {
        if (!isDirection(s)) throw new IllegalArgumentException("Невідомий напрямок");
    }

    private static String key(Source s, String what) {
        return "direction:" + s.name() + ":" + what;
    }

    private static String description(Source s) {
        return switch (s) {
            case OUTLOOK -> "Листи у скриньки підтримки (Outlook / Microsoft 365).";
            case JIRA -> "Заявки в Jira Service Management. Якщо в Jira вказано виконавця — береться він.";
            default -> "";
        };
    }
}
