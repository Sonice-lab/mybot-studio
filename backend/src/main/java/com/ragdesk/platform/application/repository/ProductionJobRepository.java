package com.ragdesk.platform.application.repository;

import com.ragdesk.platform.application.entity.ProductionJob;
import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductionJobRepository extends JpaRepository<ProductionJob, Long> {

    @Query(value = """
        SELECT job.*
        FROM production_jobs job
        JOIN support_rooms room ON room.id = job.room_id
        WHERE room.workspace_id = :workspaceId
          AND job.kind = 'INITIAL'
          AND job.status NOT IN ('COMPLETED', 'CANCELED', 'REFUNDED')
        ORDER BY job.created_at DESC, job.id DESC
        LIMIT 1
        """, nativeQuery = true)
    Optional<ProductionJob> findActiveInitialJob(@Param("workspaceId") Long workspaceId);

    @Query("select job.roomId from ProductionJob job where job.id = :jobId")
    Optional<Long> findRoomIdByJobId(@Param("jobId") Long jobId);

    @Query("select job.botId from ProductionJob job where job.id = :jobId")
    Optional<Long> findBotIdByJobId(@Param("jobId") Long jobId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select job from ProductionJob job where job.id = :jobId")
    Optional<ProductionJob> findByIdForUpdate(@Param("jobId") Long jobId);
}
