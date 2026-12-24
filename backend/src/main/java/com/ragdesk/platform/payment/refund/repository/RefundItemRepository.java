package com.ragdesk.platform.payment.refund.repository;

import com.ragdesk.platform.payment.refund.entity.RefundExecutionStatus;
import com.ragdesk.platform.payment.refund.entity.RefundItem;
import com.ragdesk.platform.payment.refund.entity.RefundStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface RefundItemRepository extends JpaRepository<RefundItem, Long> {

    List<RefundItem> findByRefundIdOrderByIdAsc(Long refundId);

    // 목록용: 여러 요청의 항목을 한 번에 (refund_id IN (…)). N+1 방지
    List<RefundItem> findByRefundIdInOrderByIdAsc(Collection<Long> refundIds);

    // 재시도 (#69): 항목이 속한 요청 ID만 (엔티티를 미리 올리지 않아 뒤의 잠금 조회가 최신 값을 읽음)
    @Query("select i.refundId from RefundItem i where i.id = :id")
    Optional<Long> findRefundIdById(@Param("id") Long id);

    // TX A (#69 잠금 순서): 신청 항목의 결제 ID만. 결제 행을 요청 행보다 먼저 잠그려고 잠금 없이 먼저 읽음
    @Query("select i.paymentId from RefundItem i where i.refundId = :refundId order by i.id")
    List<Long> findPaymentIdsByRefundId(@Param("refundId") Long refundId);

    // 재시도 (#69 잠금 순서): 항목의 결제 ID만 (결제 → 요청 → 항목 순으로 잠그려고)
    @Query("select i.paymentId from RefundItem i where i.id = :id")
    Optional<Long> findPaymentIdById(@Param("id") Long id);

    // 요청 행을 잠근 뒤 항목을 잠그며 읽음 (같은 항목을 두 번 재시도하지 않게)
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from RefundItem i where i.id = :id")
    Optional<RefundItem> findByIdForUpdate(@Param("id") Long id);

    // 자동 대조 (#69): 불명 항목 + 결과 기록 없이 오래 멈춘 진행 중 항목, 오래된 순
    @Query("""
        select i.id from RefundItem i
        where i.status = :unknown or (i.status = :processing and i.updatedAt < :staleBefore)
        order by i.id
        """)
    List<Long> findReconcileTargetIds(@Param("unknown") RefundExecutionStatus unknown,
                                      @Param("processing") RefundExecutionStatus processing,
                                      @Param("staleBefore") Instant staleBefore, Limit limit);

    // 결제 내역(C11)의 환불 상세 링크 (#69): 결제별 가장 최근 환불 요청 ID를 한 번에. excluded 상태의 요청은 제외
    @Query("""
        select i.paymentId as paymentId, max(i.refundId) as refundId
        from RefundItem i join RefundRequest r on r.id = i.refundId
        where i.paymentId in :paymentIds and r.status not in :excluded
        group by i.paymentId
        """)
    List<PaymentRefundRow> findLatestRefundIds(@Param("paymentIds") Collection<Long> paymentIds,
                                               @Param("excluded") Collection<RefundStatus> excluded);

    interface PaymentRefundRow {
        Long getPaymentId();

        Long getRefundId();
    }
}
