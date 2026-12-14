package com.ragdesk.platform.payment.refund.repository;

import com.ragdesk.platform.payment.refund.entity.RefundKind;
import com.ragdesk.platform.payment.refund.entity.RefundRequest;
import com.ragdesk.platform.payment.refund.entity.RefundStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface RefundRequestRepository extends JpaRepository<RefundRequest, Long> {

    // 같은 신청이 두 번 들어왔는지 확인 (UK request_key)
    Optional<RefundRequest> findByRequestKey(String requestKey);

    // 승인·반려·취소 경합: 행을 잠근 뒤 상태를 다시 확인
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from RefundRequest r where r.id = :id")
    Optional<RefundRequest> findByIdForUpdate(@Param("id") Long id);

    // 같은 챗봇에 아직 차단이 필요한 다른 요청이 있는지 (반려·취소 후 차단 해제 여부 판단)
    boolean existsByBotIdAndIdNotAndStatusNotIn(Long botId, Long id, Collection<RefundStatus> statuses);

    // 운영자 목록 (API-07-02). 조건이 null이면 그 조건은 안 씀. 최신순, cursorId보다 작은 id만
    @Query("""
        select r from RefundRequest r
        where (:status is null or r.status = :status)
          and (:kind is null or r.kind = :kind)
          and (:cursorId is null or r.id < :cursorId)
        order by r.id desc
        """)
    List<RefundRequest> findPage(@Param("status") RefundStatus status,
                                 @Param("kind") RefundKind kind,
                                 @Param("cursorId") Long cursorId,
                                 Limit limit);
}
