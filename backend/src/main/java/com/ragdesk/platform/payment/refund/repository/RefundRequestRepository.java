package com.ragdesk.platform.payment.refund.repository;

import com.ragdesk.platform.payment.refund.entity.RefundExecutionStatus;
import com.ragdesk.platform.payment.refund.entity.RefundKind;
import com.ragdesk.platform.payment.refund.entity.RefundRequest;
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
    // 고객 신청과 자동 등록(제작 불가 등)을 구분하지 않음: 둘 다 운영자가 승인한 뒤에만 실행 (#69, #80)
    @Query("""
        select r.id from RefundRequest r
        where r.status = :status and r.pgStartedAt is null
        order by r.id
        """)
    List<Long> findExecutableIds(@Param("status") RefundStatus status, Limit limit);

    // 결과 계산이 빠진 요청 (#69 리뷰): 진행 중·불명인데 항목은 모두 확정(성공·실패)됐고 staleBefore 전부터 그대로인 건
    // 항목 확정(TX B·대조)과 요청 결과 계산(TX C) 사이에서 멈춘 요청을 자동 대조가 정리
    @Query("""
        select r.id from RefundRequest r
        where r.status in :statuses and r.updatedAt < :staleBefore
          and not exists (
            select i.id from RefundItem i
            where i.refundId = r.id and i.status not in :settled)
        order by r.id
        """)
    List<Long> findAwaitingResultIds(@Param("statuses") Collection<RefundStatus> statuses,
                                     @Param("settled") Collection<RefundExecutionStatus> settled,
                                     @Param("staleBefore") Instant staleBefore, Limit limit);

    // #39 결제 목록·상세용 읽기 전용 조회. 페이지 내 챗봇의 최초 환불 신청 차단 여부를 한 번에 확인한다.
    // 실제 신청 시에는 챗봇과 결제 행을 잠근 뒤 findOpenForUpdate()로 다시 확인한다. (일반 토큰 기준은 같음)
    // ① 인자 2개 — 기존 호출부가 그대로 부르는 "입구"
    default List<Long> findBlockingBotIds(Collection<Long> botIds, Collection<RefundStatus> closed) {
        return findBlockingBotIds(botIds, closed, RefundKind.GENERAL_TOKEN, GENERAL_TOKEN_DONE);
    }

    // ② 인자 4개 — 실제 SQL을 실행하는 쿼리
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

    // 결제 내역 링크용 (#69): 위와 같은 기준으로, 챗봇별 가장 최근 차단 요청 ID
    @Query("""
        select r.botId as botId, max(r.id) as refundId from RefundRequest r
        where r.botId in :botIds and r.status not in :released and r.kind <> :general
        group by r.botId
        """)
    List<BotRefundRow> findBlockingRefundIds(@Param("botIds") Collection<Long> botIds,
                                             @Param("released") Collection<RefundStatus> released,
                                             @Param("general") RefundKind general);

    interface BotRefundRow {
        Long getBotId();

        Long getRefundId();
    }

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

    // #70 탈퇴 조건 확인: 챗봇들의 끝나지 않은 환불 요청 (잠그지 않음)
    // 끝난 것: 완료·반려·취소·철회 + 일반 토큰 환불의 확정 실패(새 신청 대상). 최초 환불 확정 실패는 재처리가 남아 진행 중
    default List<RefundRequest> findUnfinishedByBotIds(Collection<Long> botIds) {
        return findUnfinishedByBotIds(botIds,
            Set.of(RefundStatus.COMPLETED, RefundStatus.REJECTED, RefundStatus.CANCELED, RefundStatus.WITHDRAWN),
            RefundKind.GENERAL_TOKEN, RefundStatus.FAILED);
    }

    // #70 탈퇴 조건 확인: 최초 환불이 완료된 챗봇 (= 챗봇 종료). 잠그지 않음
    @Query("""
        select distinct r.botId from RefundRequest r
        where r.botId in :botIds and r.kind = :initial and r.status = :completed
        """)
    List<Long> findBotIdsWithCompleted(@Param("botIds") Collection<Long> botIds,
                                       @Param("initial") RefundKind initial,
                                       @Param("completed") RefundStatus completed);

    @Query("""
        select r from RefundRequest r
        where r.botId in :botIds and r.status not in :finished
          and not (r.kind = :general and r.status = :generalFailed)
        order by r.id
        """)
    List<RefundRequest> findUnfinishedByBotIds(@Param("botIds") Collection<Long> botIds,
                                               @Param("finished") Collection<RefundStatus> finished,
                                               @Param("general") RefundKind general,
                                               @Param("generalFailed") RefundStatus generalFailed);
}
