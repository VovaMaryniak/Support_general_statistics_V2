package ua.supportstats.repo;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import ua.supportstats.domain.BaRequest;

public interface BaRequestRepository extends JpaRepository<BaRequest, Long>, JpaSpecificationExecutor<BaRequest> {
}
