package ua.supportstats.repo;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import ua.supportstats.domain.BaRequest;

public interface BaRequestRepository extends JpaRepository<BaRequest, Long>, JpaSpecificationExecutor<BaRequest> {
    /** Перед видаленням користувача запам'ятовуємо його ім'я в його запитах. */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("update BaRequest r set r.managerName = :name where r.manager.id = :userId")
    int rememberManagerName(long userId, String name);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("update BaRequest r set r.receiverName = :name where r.receiver.id = :userId")
    int rememberReceiverName(long userId, String name);

    long countByManagerId(Long managerId);
}
