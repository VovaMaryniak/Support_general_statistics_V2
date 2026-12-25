package ua.supportstats.repo;

import org.springframework.data.jpa.repository.JpaRepository;

import ua.supportstats.domain.ReplyTemplate;

public interface ReplyTemplateRepository extends JpaRepository<ReplyTemplate, Long> {
}
