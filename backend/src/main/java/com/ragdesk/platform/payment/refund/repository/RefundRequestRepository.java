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
import java.util.Set;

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

    // 같은 챗봇에 차단이 필요한 다른 요청이 있는지 (반려·취소 후 차단 해제 여부 판단)
    // 일반 토큰 환불(#69)은 챗봇 차단을 켜지 않으므로 제외
    @Query("""
        select count(r) > 0 from RefundRequest r
        where r.botId = :botId and r.id <> :id and r.status not in :released and r.kind <> :general
        """)
    boolean existsOtherBlocking(@Param("botId") Long botId, @Param("id") Long id,
                                @Param("released") Collection<RefundStatus> released,
                                @Param("general") RefundKind general);

    // 신청 중복 확인 (#31 07-01): 같은 챗봇에 진행 중인 요청
    // 잠금 읽기라 스냅샷이 아니라 최신 커밋을 봄 → 동시에 두 번 신청해도 뒤의 요청이 앞의 요청을 봄
    // 일반 토큰 환불(#69)은 진행 중일 때만 셈: 끝난 건(완료·확정 실패)이 최초 환불 신청을 막지 않게
    default List<RefundRequest> findOpenForUpdate(Long botId, Collection<RefundStatus> closed) {
        return findOpenForUpdate(botId, closed, RefundKind.GENERAL_TOKEN, GENERAL_TOKEN_DONE);
    }

    Set<RefundStatus> GENERAL_TOKEN_DONE = Set.of(RefundStatus.COMPLETED, RefundStatus.FAILED);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        select r from RefundRequest r
        where r.botId = :botId and r.status not in :closed
          and not (r.kind = :general and r.status in :generalDone)
        """)
    List<RefundRequest> findOpenForUpdate(@Param("botId") Long botId,
                                          @Param("closed") Collection<RefundStatus> closed,
                                          @Param("general") RefundKind general,
                                          @Param("generalDone") Collection<RefundStatus> generalDone);

    // 실행 대기 (#31 4차): 승인됐고 아직 시작하지 않은 요청, 오래된 순 (스케줄러가 한 번에 정해진 수만큼)
    // 실행 연결 전까지 제외 (1차 실행 조건과 달라 매번 오류가 남): 자동 등록 건, 일반 토큰 환불 (#69)
    default List<Long> findExecutableIds(RefundStatus status, Limit limit) {
        return findExecutableIds(status, RefundKind.GENERAL_TOKEN, limit);
    }

    @Query("""
        select r.id from RefundRequest r
        where r.status = :status and r.pgStartedAt is null and r.autoCreated = false and r.kind <> :excluded
        order by r.id
        """)
    List<Long> findExecutableIds(@Param("status") RefundStatus status, @Param("excluded") RefundKind excluded,
                                 Limit limit);

    // #39 결제 목록·상세용 읽기 전용 조회. 페이지 내 챗봇의 최초 환불 신청 차단 여부를 한 번에 확인한다.
    // 실제 신청 시에는 챗봇과 결제 행을 잠근 뒤 findOpenForUpdate()로 다시 확인한다. (일반 토큰 기준은 같음)
    default List<Long> findBlockingBotIds(Collection<Long> botIds, Collection<RefundStatus> closed) {
        return findBlockingBotIds(botIds, closed, RefundKind.GENERAL_TOKEN, GENERAL_TOKEN_DONE);
    }

    @Query("""
        select distinct r.botId from RefundRequest r
        where r.botId in :botIds and r.status not in :closed
          and not (r.kind = :general and r.status in :generalDone)
        """)
    List<Long> findBlockingBotIds(@Param("botIds") Collection<Long> botIds,
                                  @Param("closed") Collection<RefundStatus> closed,
                                  @Param("general") RefundKind general,
                                  @Param("generalDone") Collection<RefundStatus> generalDone);

    // #69 일반 토큰 환불 자격 표시용: 챗봇 차단(refund_block)을 켠 진행 중 요청이 있는 챗봇 (일반 토큰 환불 제외)
    @Query("""
        select distinct r.botId from RefundRequest r
        where r.botId in :botIds and r.status not in :released and r.kind <> :general
        """)
    List<Long> findRefundBlockedBotIds(@Param("botIds") Collection<Long> botIds,
                                       @Param("released") Collection<RefundStatus> released,
                                       @Param("general") RefundKind general);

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
