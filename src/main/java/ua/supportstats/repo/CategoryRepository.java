package ua.supportstats.repo;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ua.supportstats.domain.Category;

public interface CategoryRepository extends JpaRepository<Category, Long> {
    Optional<Category> findByNameIgnoreCase(String name);

    List<Category> findByActiveTrueOrderByName();

    List<Category> findAllByOrderByActiveDescNameAsc();

    @Query("select i.category.id, count(i) from Interaction i where i.category is not null group by i.category.id")
    List<Object[]> usageCounts();
}
