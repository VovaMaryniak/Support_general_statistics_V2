package ua.supportstats.repo;

import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import ua.supportstats.domain.Interaction;
import ua.supportstats.domain.Source;

public interface InteractionRepository extends JpaRepository<Interaction, Long>, JpaSpecificationExecutor<Interaction> {

    Optional<Interaction> findBySourceAndExternalId(Source source, String externalId);

    long countByCategoryId(Long categoryId);

    /** Дзвінки Binotel з цих номерів, починаючи з моменту (для «чи передзвонили після пропущеного»). */
    @Query("select i from Interaction i left join fetch i.managerUser where i.source = ua.supportstats.domain.Source.BINOTEL"
            + " and i.customerPhone in :phones and i.createdAt > :from order by i.createdAt")
    List<Interaction> findCallsByPhonesSince(java.util.Collection<String> phones, java.time.Instant from);

    Optional<Interaction> findFirstBySourceAndThreadKeyOrderByCreatedAtDesc(Source source, String threadKey);

    /** Попередні звернення з тим самим телефоном, де є хоч якісь дані клієнта. */
    @Query("""
            select i from Interaction i
            where i.customerPhone = :phone
              and (i.customerName <> '' or i.customerOrg <> '' or i.customerPosition <> '')
            order by i.createdAt desc""")
    List<Interaction> findWithCustomerDataByPhone(String phone, Pageable pageable);

    @Query("select distinct i.channel from Interaction i where i.channel <> '' order by i.channel")
    List<String> distinctChannels();

    @Query("select distinct i.chatId from Interaction i where i.source = :source and i.chatId <> '' order by i.chatId")
    List<String> distinctLines(ua.supportstats.domain.Source source);

    @Modifying
    @Query("delete from Interaction i where i.externalId like 'demo-%'")
    int deleteDemo();

    long countByExternalIdStartingWith(String prefix);
}
