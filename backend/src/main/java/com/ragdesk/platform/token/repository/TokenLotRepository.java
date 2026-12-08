package com.ragdesk.platform.token.repository;

import java.util.List;
import java.util.Optional;

import com.ragdesk.platform.token.entity.TokenLot;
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
}
