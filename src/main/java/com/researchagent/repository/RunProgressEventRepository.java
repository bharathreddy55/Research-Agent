package com.researchagent.repository;

import com.researchagent.entity.RunProgressEventEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface RunProgressEventRepository extends JpaRepository<RunProgressEventEntity, RunProgressEventEntity.Key> {
    List<RunProgressEventEntity> findByRunIdAndSequenceGreaterThanOrderBySequenceAsc(String runId, long sequence, Pageable page);
    Optional<RunProgressEventEntity> findFirstByRunIdOrderBySequenceAsc(String runId);

    @Modifying
    @Query(value = "DELETE FROM run_progress_events WHERE created_at < :cutoff AND run_id IN "
            + "(SELECT id FROM runs WHERE status IN ('COMPLETED','FAILED','CANCELLED'))", nativeQuery = true)
    int deleteExpiredTerminalEvents(@Param("cutoff") Instant cutoff);
}
