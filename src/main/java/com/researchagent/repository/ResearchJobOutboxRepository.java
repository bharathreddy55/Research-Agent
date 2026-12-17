package com.researchagent.repository;

import com.researchagent.entity.ResearchJobOutboxEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ResearchJobOutboxRepository extends JpaRepository<ResearchJobOutboxEntity, String> {
    long countByStatusInAndCreatedAtBefore(List<String> statuses, Instant createdAt);
    @Query("select o.runId from ResearchJobOutboxEntity o where "
            + "(o.status = 'PENDING' and o.nextAttemptAt <= :now) or "
            + "(o.status = 'CLAIMED' and o.leaseExpiresAt <= :now) order by o.createdAt asc")
    List<String> findDueIds(@Param("now") Instant now, Pageable page);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from ResearchJobOutboxEntity o where o.runId = :runId")
    Optional<ResearchJobOutboxEntity> findByIdForUpdate(@Param("runId") String runId);
}
