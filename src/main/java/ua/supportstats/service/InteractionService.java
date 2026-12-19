package ua.supportstats.service;

import java.util.List;
import java.util.function.Consumer;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ua.supportstats.domain.Interaction;
import ua.supportstats.domain.Source;
import ua.supportstats.repo.InteractionRepository;

/** Збереження звернень без дублів за (source, external_id). */
@Service
public class InteractionService {

    public record UpsertResult(Interaction interaction, boolean created) {
    }

    private final InteractionRepository repo;
    private final DirectionService directions;
    private final ManagerNameService names;

    public InteractionService(InteractionRepository repo, DirectionService directions, ManagerNameService names) {
        this.repo = repo;
        this.directions = directions;
        this.names = names;
    }

    /** Ім'я менеджера з джерела → поточне ім'я користувача, якщо це його інше (старе) ім'я. */
    public String managerName(String raw) {
        return names.resolve(raw);
    }

    /**
     * Створює або оновлює звернення.
     *
     * @param sourceFields поля, якими «володіє» джерело: застосовуються щоразу
     * @param createOnly   поля, що задаються лише при створенні (далі їх може правити людина)
     * @param autofillCustomer підтягнути ПІБ, заклад і посаду за телефоном з попередніх звернень
     */
    @Transactional
    public UpsertResult upsert(Source source, String externalId, java.time.Instant createdAt,
                               Consumer<Interaction> sourceFields, Consumer<Interaction> createOnly,
                               boolean autofillCustomer) {
        var existing = repo.findBySourceAndExternalId(source, externalId);
        if (existing.isPresent()) {
            Interaction it = existing.get();
            it.setCreatedAt(createdAt);
            sourceFields.accept(it);
            it.setCustomerPhone(Phones.normalize(it.getCustomerPhone()));
            it.setManager(names.resolve(it.getManager()));
            return new UpsertResult(it, false);
        }
        Interaction it = new Interaction(source, externalId, createdAt);
        sourceFields.accept(it);
        if (createOnly != null) createOnly.accept(it);
        it.setCustomerPhone(Phones.normalize(it.getCustomerPhone()));
        it.setManager(names.resolve(it.getManager())); // інше ім'я менеджера → поточне ім'я користувача
        if (autofillCustomer) autofill(it);
        directions.assignIfNeeded(it); // відповідальний за напрямок (Outlook, Jira), якщо увімкнено
        return new UpsertResult(repo.save(it), true);
    }

    @Transactional
    public UpsertResult upsert(Source source, String externalId, java.time.Instant createdAt,
                               Consumer<Interaction> sourceFields) {
        return upsert(source, externalId, createdAt, sourceFields, null, false);
    }

    void autofill(Interaction it) {
        if (it.getCustomerPhone().isBlank()) return;
        List<Interaction> previous = repo.findWithCustomerDataByPhone(it.getCustomerPhone(), PageRequest.of(0, 20));
        for (Interaction p : previous) {
            if (it.getCustomerName().isBlank()) it.setCustomerName(p.getCustomerName());
            if (it.getCustomerOrg().isBlank()) it.setCustomerOrg(p.getCustomerOrg());
            if (it.getCustomerPosition().isBlank()) it.setCustomerPosition(p.getCustomerPosition());
            if (!it.getCustomerName().isBlank() && !it.getCustomerOrg().isBlank() && !it.getCustomerPosition().isBlank()) {
                break;
            }
        }
    }
}
