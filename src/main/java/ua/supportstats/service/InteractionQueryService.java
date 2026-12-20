package ua.supportstats.service;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import jakarta.persistence.criteria.Predicate;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.CallStatus;
import ua.supportstats.domain.Direction;
import ua.supportstats.domain.Interaction;
import ua.supportstats.domain.Source;
import ua.supportstats.repo.InteractionRepository;

/** Список звернень з фільтрами, пошуком і швидкими видами (усі / пропущені / без картки). */
@Service
public class InteractionQueryService {
    private final InteractionRepository repo;
    private final ZoneId zone;

    public InteractionQueryService(InteractionRepository repo, AppProperties props) {
        this.repo = repo;
        this.zone = props.timeZone();
    }

    @Transactional(readOnly = true)
    public Page<Interaction> page(Filters f, Pageable pageable) {
        Page<Interaction> page = repo.findAll(spec(f), pageable);
        page.forEach(i -> { if (i.getCategory() != null) i.getCategory().getName(); });
        return page;
    }

    public long count(Filters f) {
        return repo.count(spec(f));
    }

    public Specification<Interaction> spec(Filters f) {
        return (root, query, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            ps.add(cb.greaterThanOrEqualTo(root.get("createdAt"), f.fromInstant(zone)));
            ps.add(cb.lessThan(root.get("createdAt"), f.toInstantExclusive(zone)));
            if (f.source() != null) ps.add(cb.equal(root.get("source"), f.source()));
            if (!f.channel().isEmpty()) ps.add(cb.equal(root.get("channel"), f.channel()));
            if (!f.line().isEmpty()) ps.add(cb.equal(root.get("chatId"), f.line()));
            String m = f.manager();
            if ("none".equals(m)) {
                ps.add(cb.isNull(root.get("managerUser")));
                ps.add(cb.equal(root.get("manager"), ""));
            } else if (m.startsWith(StatsService.USER_KEY)) {
                ps.add(cb.equal(root.get("managerUser").get("id"), StatsService.parseId(m)));
            } else if (!m.isEmpty()) {
                ps.add(cb.isNull(root.get("managerUser")));
                ps.add(cb.equal(root.get("manager"), m));
            }
            if ("none".equals(f.category())) {
                ps.add(cb.isNull(root.get("category")));
            } else if (!f.category().isEmpty()) {
                try {
                    ps.add(cb.equal(root.get("category").get("id"), Long.parseLong(f.category())));
                } catch (NumberFormatException ignored) {
                }
            }
            switch (f.view()) {
                case "missed" -> {
                    ps.add(cb.equal(root.get("source"), Source.BINOTEL));
                    ps.add(cb.equal(root.get("direction"), Direction.IN));
                    ps.add(cb.equal(root.get("status"), CallStatus.MISSED));
                }
                case "nocard" -> {
                    ps.add(cb.equal(root.get("source"), Source.BINOTEL));
                    ps.add(cb.equal(root.get("direction"), Direction.IN));
                    ps.add(cb.equal(root.get("status"), CallStatus.ANSWERED));
                    ps.add(cb.equal(root.get("question"), ""));
                    ps.add(cb.isNull(root.get("category")));
                }
                case "counted" -> {
                    ps.add(cb.notEqual(root.get("direction"), Direction.OUT));
                    ps.add(cb.not(cb.and(cb.equal(root.get("source"), Source.BINOTEL),
                            cb.equal(root.get("status"), CallStatus.MISSED))));
                }
                default -> {
                }
            }
            if (!f.q().isEmpty()) {
                String like = "%" + f.q().toLowerCase(Locale.ROOT) + "%";
                String digits = f.q().replaceAll("\\D", "");
                List<Predicate> any = new ArrayList<>();
                for (String field : List.of("customerName", "customerOrg", "question", "comment", "manager", "externalId")) {
                    any.add(cb.like(cb.lower(root.get(field)), like));
                }
                // пошук і за поточним ПІБ менеджера
                var mu = root.join("managerUser", jakarta.persistence.criteria.JoinType.LEFT);
                any.add(cb.like(cb.lower(mu.get("fullName")), like));
                if (digits.length() >= 3) any.add(cb.like(root.get("customerPhone"), "%" + digits + "%"));
                ps.add(cb.or(any.toArray(Predicate[]::new)));
            }
            return cb.and(ps.toArray(Predicate[]::new));
        };
    }
}
