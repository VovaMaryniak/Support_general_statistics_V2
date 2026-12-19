package ua.supportstats.repo;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import ua.supportstats.domain.Instruction;

public interface InstructionRepository extends JpaRepository<Instruction, Long> {
    List<Instruction> findAllByOrderByEditedOnDescIdDesc();
}
