package ua.supportstats.repo;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import ua.supportstats.domain.DirectionMember;
import ua.supportstats.domain.Source;

public interface DirectionMemberRepository extends JpaRepository<DirectionMember, Long> {
    List<DirectionMember> findBySourceOrderByPositionAscIdAsc(Source source);

    Optional<DirectionMember> findBySourceAndUserId(Source source, Long userId);

    List<DirectionMember> findByUserId(Long userId);
}
