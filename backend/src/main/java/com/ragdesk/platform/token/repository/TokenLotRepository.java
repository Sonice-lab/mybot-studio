package com.ragdesk.platform.token.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import com.ragdesk.platform.token.entity.TokenLot;
import com.ragdesk.platform.token.entity.TokenLotKind;
import com.ragdesk.platform.token.service.LotSummary;
import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TokenLotRepository extends JpaRepository<TokenLot, Long> {

    // 같은 지급이 이미 됐는지 (UK grant_key)
    boolean existsByGrantKey(String grantKey);

    // 예약에 쓸 묶음 1개를 잠가서 고름 (ERD 7.3): 기본 먼저, 유료는 오래된 순(생성 시각, id), 환불 잠금 제외
    // kind 문자열 순서가 BASIC < PAID라서 kind 오름차순 = 기본 먼저
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select l from TokenLot l
            where l.walletId = :walletId and l.available > 0 and l.refundLocked = false
            order by l.kind asc, l.createdAt asc, l.id asc
            """)
    List<TokenLot> findUsableForUpdate(@Param("walletId") long walletId, Limit limit);

    default Optional<TokenLot> findFirstUsableForUpdate(long walletId) {
        return findUsableForUpdate(walletId, Limit.of(1)).stream().findFirst();
    }

    // 정산할 예약의 묶음 잠금
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from TokenLot l where l.id = :id")
    Optional<TokenLot> findByIdForUpdate(@Param("id") long id);

    // #67 환불용: 지갑의 유료 묶음을 오래된 순(예약과 같은 정렬)으로 잠가서 읽음
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select l from TokenLot l
            where l.walletId = :walletId and l.kind = :kind
            order by l.createdAt asc, l.id asc
            """)
    List<TokenLot> findByKindForUpdate(@Param("walletId") long walletId, @Param("kind") TokenLotKind kind);

    // API-06-09 잔액 계산: 종류·환불 잠금 여부별 가용 합계
    @Query("""
            select new com.ragdesk.platform.token.repository.LotBalance(l.kind, l.refundLocked, sum(l.available))
            from TokenLot l
            where l.walletId = :walletId
            group by l.kind, l.refundLocked
            """)
    List<LotBalance> sumAvailableByKind(@Param("walletId") long walletId);

    // #69 결제 목록 자격 표시용: 결제 ID들의 유료 묶음 (잠그지 않음)
    List<TokenLot> findByPaymentIdIn(Collection<Long> paymentIds);

    // #70 탈퇴 조건 확인: 챗봇들의 모든 묶음 요약 (잠그지 않음, 값만 조회)
    @Query("""
            select new com.ragdesk.platform.token.service.LotSummary(
                w.botId, l.id, l.kind, l.paymentId, l.initialQty, l.available, l.reserved, l.used, l.refundLocked)
            from TokenLot l, TokenWallet w
            where l.walletId = w.id and w.botId in :botIds
            order by w.botId, l.id
            """)
    List<LotSummary> findSummariesByBotIds(@Param("botIds") Collection<Long> botIds);

    // #70 탈퇴 포기: 지갑의 모든 묶음을 잠가서 읽음 (예약과 같은 정렬)
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select l from TokenLot l
            where l.walletId = :walletId
            order by l.kind asc, l.createdAt asc, l.id asc
            """)
    List<TokenLot> findAllForUpdate(@Param("walletId") long walletId);
}
