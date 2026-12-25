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
    /** Фільтр списку: managerId == null — запити всіх менеджерів. */
    public record Query(Long managerId, BaRequest.Status status, String q) {
    }

    /** Дані звернення: дата, телефон ініціатора, менеджер, який отримав запит (null — той, хто фіксує). */
    public record Details(java.time.LocalDate requestDate, String phone, Long receiverId) {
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
        return create(author, establishment, contactPerson, text, null);
    }

    @Transactional
    public BaRequest create(AppUser author, String establishment, String contactPerson, String text, Details d) {
        BaRequest r = new BaRequest(author);
        fill(r, establishment, contactPerson, text);
        details(r, d);
        return repo.save(r);
    }

    @Transactional
    public void update(long id, AppUser actor, boolean admin, String establishment, String contactPerson, String text,
                       BaRequest.Status status, String decisionComment) {
        update(id, actor, admin, establishment, contactPerson, text, status, decisionComment, null);
    }

    @Transactional
    public void update(long id, AppUser actor, boolean admin, String establishment, String contactPerson, String text,
                       BaRequest.Status status, String decisionComment, Details d) {
        BaRequest r = editable(id, actor, admin);
        fill(r, establishment, contactPerson, text);
        details(r, d);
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

    /** Запит для перегляду (напр., знімок для історії змін). */
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public java.util.Optional<BaRequest> find(long id) {
        return repo.findById(id);
    }

    private BaRequest editable(long id, AppUser actor, boolean admin) {
        BaRequest r = repo.findById(id).orElseThrow(() -> new IllegalArgumentException("Запит не знайдено"));
        if (!admin && !r.isOwnedBy(actor)) {
            throw new IllegalArgumentException("Можна змінювати лише власні запити");
        }
        return r;
    }

    private void details(BaRequest r, Details d) {
        if (d == null) return;
        if (d.requestDate() != null) {
            if (d.requestDate().isAfter(java.time.LocalDate.now().plusDays(1)) || d.requestDate().isBefore(java.time.LocalDate.of(2000, 1, 1)))
                throw new IllegalArgumentException("Невірна дата звернення");
            r.setRequestDate(d.requestDate());
        }
        String phone = d.phone() == null ? "" : d.phone().strip();
        if (!phone.isEmpty()) {
            phone = Phones.normalize(phone);
            if (phone.length() < 9 || phone.length() > 15) throw new IllegalArgumentException("Невірний номер телефону ініціатора");
        }
        r.setInitiatorPhone(phone);
        if (d.receiverId() != null) {
            r.setReceiver(users.findById(d.receiverId()).orElseThrow(() -> new IllegalArgumentException("Оберіть менеджера, який отримав запит")));
        }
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
            if (q.managerId() != null) { // зафіксував або отримав запит від клієнта
                ps.add(cb.or(cb.equal(root.get("manager").get("id"), q.managerId()),
                        cb.equal(root.get("receiver").get("id"), q.managerId())));
            }
            if (q.status() != null) ps.add(cb.equal(root.get("status"), q.status()));
            if (q.q() != null && !q.q().isBlank()) {
                String like = "%" + q.q().strip().toLowerCase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
                String digits = q.q().replaceAll("\\D", "").replaceFirst("^0", "");
                var phone = digits.length() >= 3 ? cb.like(root.get("initiatorPhone"), "%" + digits + "%") : cb.disjunction();
                ps.add(cb.or(phone, cb.like(cb.lower(root.get("establishment")), like, '\\'),
                        cb.like(cb.lower(root.get("contactPerson")), like, '\\'),
                        cb.like(cb.lower(root.get("receiverName")), like, '\\'),
                        cb.like(cb.lower(root.get("text")), like, '\\')));
            }
            return cb.and(ps.toArray(Predicate[]::new));
        };
    }
}
