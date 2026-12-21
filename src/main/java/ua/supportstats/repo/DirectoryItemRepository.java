package ua.supportstats.repo;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import ua.supportstats.domain.DirectoryItem;

public interface DirectoryItemRepository extends JpaRepository<DirectoryItem, Long> {
    List<DirectoryItem> findByKind(DirectoryItem.Kind kind);

    List<DirectoryItem> findByKindAndActiveTrueOrderByName(DirectoryItem.Kind kind);

    Optional<DirectoryItem> findFirstByKindAndNameIgnoreCase(DirectoryItem.Kind kind, String name);
}
