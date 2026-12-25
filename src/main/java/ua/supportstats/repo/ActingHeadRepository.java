package ua.supportstats.repo;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ua.supportstats.domain.ActingHead;

public interface ActingHeadRepository extends JpaRepository<ActingHead, Long> {
    List<ActingHead> findAllByOrderByFromDateDesc();

    @Query("SELECT a FROM ActingHead a WHERE a.fromDate <= :day AND a.toDate >= :day")
    List<ActingHead> activeOn(LocalDate day);

    @Query("SELECT a FROM ActingHead a WHERE a.fromDate <= :to AND a.toDate >= :from AND (:exceptId IS NULL OR a.id <> :exceptId)")
    List<ActingHead> overlapping(LocalDate from, LocalDate to, Long exceptId);
}
