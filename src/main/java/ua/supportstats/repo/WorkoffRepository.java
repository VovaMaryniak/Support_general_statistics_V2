package ua.supportstats.repo;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import ua.supportstats.domain.Workoff;

public interface WorkoffRepository extends JpaRepository<Workoff, Long> {
    List<Workoff> findAllByOrderByDateDescIdDesc();

    List<Workoff> findByUserIdOrderByDateDescIdDesc(Long userId);
}
