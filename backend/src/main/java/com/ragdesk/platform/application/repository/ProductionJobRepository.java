package com.ragdesk.platform.application.repository;

import com.ragdesk.platform.application.entity.ProductionJob;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductionJobRepository extends JpaRepository<ProductionJob, Long> {

    @Query(value = """
            SELECT job.id
            FROM production_jobs job
            JOIN support_rooms room ON room.id = job.room_id
            WHERE room.workspace_id = :workspaceId
              AND job.kind = 'INITIAL'
              AND job.status NOT IN ('COMPLETED', 'CANCELED', 'REFUNDED')
            ORDER BY job.created_at DESC, job.id DESC
            LIMIT 1
            """, nativeQuery = true)
    Optional<Long> findActiveInitialJobId(@Param("workspaceId") Long workspaceId);
}
