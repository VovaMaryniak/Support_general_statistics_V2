package ua.supportstats.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.persistence.criteria.Predicate;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.BaRequest;
import ua.supportstats.repo.AppUserRepository;
import ua.supportstats.repo.BaRequestRepository;

/**
 * Запити від закладів на обговорення з бізнес-аналітиками.
 * Менеджер бачить і змінює лише свої запити, адміністратор — усі.
 */
@Service
public class BaRequestService {
    /** Фільтр списку: managerId == null — усі менеджери (лише для адміна). */
    public record Query(Long managerId, BaRequest.Status status, String q) {
    }

    private final BaRequestRepository repo;
    private final AppUserRepository users;

    public BaRequestService(BaRequestRepository repo, AppUserRepository users) {
        this.repo = repo;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public Page<BaRequest> page(Query query, Pageable pageable) {
        return repo.findAll(spec(query), pageable);
    }

    @Transactional(readOnly = true)
    public List<BaRequest> all(Query query) {
        return repo.findAll(spec(query), org.springframework.data.domain.Sort.by(
                org.springframework.data.domain.Sort.Direction.DESC, "createdAt", "id"));
    }

    @Transactional(readOnly = true)
    public Map<String, Long> counts(Query query) {
        Map<String, Long> m = new LinkedHashMap<>();
        for (BaRequest.Status s : BaRequest.Status.values()) {
            m.put(s.name(), repo.count(spec(new Query(query.managerId(), s, query.q()))));
        }
        return m;
    }

    @Transactional
    public BaRequest create(AppUser author, String establishment, String contactPerson, String text) {
        BaRequest r = new BaRequest(author);
        fill(r, establishment, contactPerson, text);
        return repo.save(r);
    }

    @Transactional
    public void update(long id, AppUser actor, boolean admin, String establishment, String contactPerson, String text,
                       BaRequest.Status status, String decisionComment) {
        BaRequest r = editable(id, actor, admin);
        fill(r, establishment, contactPerson, text);
        r.setStatus(status);
        r.setDecisionComment(limit(decisionComment, 4000, "Коментар"));
        r.touch();
    }

    @Transactional
    public void setStatus(long id, AppUser actor, boolean admin, BaRequest.Status status) {
        BaRequest r = editable(id, actor, admin);
        r.setStatus(status);
        r.touch();
    }

    @Transactional
    public void delete(long id, AppUser actor, boolean admin) {
        repo.delete(editable(id, actor, admin));
    }

    public List<AppUser> managers() {
        return users.findAllByOrderByUsername();
    }

    private BaRequest editable(long id, AppUser actor, boolean admin) {
        BaRequest r = repo.findById(id).orElseThrow(() -> new IllegalArgumentException("Запит не знайдено"));
        if (!admin && !r.getManager().getId().equals(actor.getId())) {
            throw new IllegalArgumentException("Можна змінювати лише власні запити");
        }
        return r;
    }

    private static void fill(BaRequest r, String establishment, String contactPerson, String text) {
        String e = limit(establishment, 200, "Заклад");
        String t = limit(text, 4000, "Запит");
        if (e.isEmpty()) throw new IllegalArgumentException("Вкажіть заклад, від якого надійшов запит");
        if (t.isEmpty()) throw new IllegalArgumentException("Опишіть суть запиту");
        r.setEstablishment(e);
        r.setContactPerson(limit(contactPerson, 200, "Контактна особа"));
        r.setText(t);
    }

    private static String limit(String v, int max, String field) {
        String s = v == null ? "" : v.strip();
        if (s.length() > max) throw new IllegalArgumentException(field + ": задовгий текст (максимум " + max + " символів)");
        return s;
    }

    private static Specification<BaRequest> spec(Query q) {
        return (root, cq, cb) -> {
            var ps = new java.util.ArrayList<Predicate>();
            if (q.managerId() != null) ps.add(cb.equal(root.get("manager").get("id"), q.managerId()));
            if (q.status() != null) ps.add(cb.equal(root.get("status"), q.status()));
            if (q.q() != null && !q.q().isBlank()) {
                String like = "%" + q.q().strip().toLowerCase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
                ps.add(cb.or(cb.like(cb.lower(root.get("establishment")), like, '\\'),
                        cb.like(cb.lower(root.get("contactPerson")), like, '\\'),
                        cb.like(cb.lower(root.get("text")), like, '\\')));
            }
            return cb.and(ps.toArray(Predicate[]::new));
        };
    }
}
