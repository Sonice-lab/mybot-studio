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

    // 자동 등록 중복 확인·철회 (#69): 잠금 읽기라 호출자 트랜잭션의 스냅샷이 아니라 최신 커밋을 봄
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from RefundRequest r where r.requestKey = :requestKey")
    Optional<RefundRequest> findByRequestKeyForUpdate(@Param("requestKey") String requestKey);

    // 승인·반려·취소 경합: 행을 잠근 뒤 상태를 다시 확인
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from RefundRequest r where r.id = :id")
    Optional<RefundRequest> findByIdForUpdate(@Param("id") Long id);

    // 같은 챗봇에 아직 차단이 필요한 다른 요청이 있는지 (반려·취소 후 차단 해제 여부 판단)
    boolean existsByBotIdAndIdNotAndStatusNotIn(Long botId, Long id, Collection<RefundStatus> statuses);

    // 신청 중복 확인 (#31 07-01): 같은 챗봇에 진행 중인 요청
    // 잠금 읽기라 스냅샷이 아니라 최신 커밋을 봄 → 동시에 두 번 신청해도 뒤의 요청이 앞의 요청을 봄
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from RefundRequest r where r.botId = :botId and r.status not in :closed")
    List<RefundRequest> findOpenForUpdate(@Param("botId") Long botId,
                                          @Param("closed") Collection<RefundStatus> closed);

    // 실행 대기 (#31 4차): 승인됐고 아직 시작하지 않은 요청, 오래된 순 (스케줄러가 한 번에 정해진 수만큼)
    // 자동 등록 건(#69)은 실행 연결 전까지 제외: 1차 실행 조건(제작 완료·고객 신청)과 달라 매번 오류가 남
    @Query("""
        select r.id from RefundRequest r
        where r.status = :status and r.pgStartedAt is null and r.autoCreated = false
        order by r.id
        """)
    List<Long> findExecutableIds(@Param("status") RefundStatus status, Limit limit);
    // #39 결제 목록·상세용 읽기 전용 조회. 페이지 내 챗봇의 신청 차단 여부를 한 번에 확인한다.
    // 실제 신청 시에는 챗봇과 결제 행을 잠근 뒤 findOpenForUpdate()로 다시 확인한다.
    @Query("""
        select distinct r.botId from RefundRequest r
        where r.botId in :botIds and r.status not in :closed
        """)
    List<Long> findBlockingBotIds(@Param("botIds") Collection<Long> botIds,
                                  @Param("closed") Collection<RefundStatus> closed);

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
