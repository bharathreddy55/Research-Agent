package com.researchagent.repository;

import com.researchagent.entity.RunEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import jakarta.persistence.LockModeType;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

@Repository
public interface RunRepository extends JpaRepository<RunEntity, String> {
    long countByUserIdAndStatusIn(String userId, Collection<String> statuses);
    long countByStatusAndFinishedAtAfter(String status, Instant finishedAt);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM RunEntity r WHERE r.id = :id")
    Optional<RunEntity> findByIdForUpdate(@Param("id") String id);

    @Query("SELECT r.status FROM RunEntity r WHERE r.id = :id")
    Optional<String> findStatusById(@Param("id") String id);

    @Query(value = "SELECT CURRENT_TIMESTAMP", nativeQuery = true)
    Instant databaseNow();

    @Query("SELECT CASE WHEN COUNT(r) > 0 THEN TRUE ELSE FALSE END FROM RunEntity r "
            + "WHERE r.id = :id AND r.attemptId = :attemptId AND r.status NOT IN ('COMPLETED', 'FAILED', 'CANCELLED') "
            + "AND r.leaseExpiresAt > CURRENT_TIMESTAMP")
    boolean hasActiveLease(@Param("id") String id, @Param("attemptId") String attemptId);

    @Query("SELECT r.id FROM RunEntity r WHERE r.attemptId IS NOT NULL "
            + "AND r.status NOT IN ('COMPLETED', 'FAILED', 'CANCELLED', 'PENDING', 'QUEUED') "
            + "AND r.leaseExpiresAt < CURRENT_TIMESTAMP")
    List<String> findExpiredWorkerRunIds(Pageable page);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE RunEntity r SET r.status = 'FAILED', r.failureReason = :reason, r.finishedAt = :finishedAt "
            + "WHERE r.id = :id AND r.attemptId = :attemptId "
            + "AND r.status NOT IN ('COMPLETED', 'FAILED', 'CANCELLED', 'PENDING', 'QUEUED') "
            + "AND r.leaseExpiresAt < CURRENT_TIMESTAMP")
    int failIfLeaseExpired(@Param("id") String id, @Param("attemptId") String attemptId,
                           @Param("reason") String reason, @Param("finishedAt") Instant finishedAt);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE RunEntity r SET r.status = 'FAILED', r.failureReason = :reason, r.finishedAt = :finishedAt "
            + "WHERE r.id = :id AND r.status NOT IN ('COMPLETED', 'FAILED', 'CANCELLED')")
    int failIfActive(@Param("id") String id, @Param("reason") String reason, @Param("finishedAt") Instant finishedAt);
    Optional<RunEntity> findByIdAndUserId(String id, String userId);
    Page<RunEntity> findByUserId(String userId, Pageable pageable);
    List<RunEntity> findByStatus(String status);
    List<RunEntity> findAllByOrderByStartedAtDesc();

    /** Sum cost_paise for all runs that started at or after the given Instant (Audit B4). */
    @Query("SELECT COALESCE(SUM(r.costPaise), 0) FROM RunEntity r WHERE r.startedAt >= :startedAt")
    long sumCostPaiseByStartedAtAfter(@Param("startedAt") Instant startedAt);
}
