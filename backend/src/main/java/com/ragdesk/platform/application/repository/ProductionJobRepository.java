package com.ragdesk.platform.application.repository;

import com.ragdesk.platform.application.entity.ProductionJob;
import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import java.util.Collection;
import java.util.List;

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

    // #70 탈퇴 조건: 워크스페이스의 끝나지 않은 제작 업무 ID (최초 제작·PDF 교체 모두), ID 오름차순. 잠그지 않음
    @Query(value = """
        SELECT job.id
        FROM production_jobs job
        JOIN support_rooms room ON room.id = job.room_id
        WHERE room.workspace_id = :workspaceId
          AND job.status NOT IN ('COMPLETED', 'CANCELED', 'IMPOSSIBLE', 'REFUNDED', 'QUOTE_EXPIRED')
        ORDER BY job.id
        """, nativeQuery = true)
    List<Long> findOpenJobIds(@Param("workspaceId") Long workspaceId);

    @Query("select job.roomId from ProductionJob job where job.id = :jobId")
    Optional<Long> findRoomIdByJobId(@Param("jobId") Long jobId);

    @Query("select job.botId from ProductionJob job where job.id = :jobId")
    Optional<Long> findBotIdByJobId(@Param("jobId") Long jobId);

    // #39 결제 조회용. 페이지에 포함된 결제의 제작 유형과 상태만 잠금 없이 읽는다.
    // 같은 결제에 제작 작업이 여러 건 연결된 경우에는 환불 자격을 부여할 수 없도록 제외한다.
    @Query("""
        select job.paidPaymentId as paymentId, job.kind as kind, job.status as status
        from ProductionJob job
        where job.paidPaymentId in :paymentIds
          and not exists (
              select other.id from ProductionJob other
              where other.paidPaymentId = job.paidPaymentId and other.id <> job.id
          )
        """)
    List<PaidJobRefundFacts> findPaidJobRefundFacts(
        @Param("paymentIds") Collection<Long> paymentIds
    );

    interface PaidJobRefundFacts {
        Long getPaymentId();

        String getKind();

        ProductionJobStatus getStatus();
    }

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select job from ProductionJob job where job.id = :jobId")
    Optional<ProductionJob> findByIdForUpdate(@Param("jobId") Long jobId);
}
