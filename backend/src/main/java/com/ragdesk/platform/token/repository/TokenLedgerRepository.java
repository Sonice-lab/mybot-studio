package com.ragdesk.platform.token.repository;

import java.util.List;

import com.ragdesk.platform.token.entity.TokenLedger;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TokenLedgerRepository extends JpaRepository<TokenLedger, Long> {

    // API-06-10 원장 목록. 최신순, cursorId보다 작은 id만 (null이면 첫 페이지)
    // 원장은 추가만 되고 id가 자동 증가 → id 순서 = 생성 순서, 인덱스 (wallet_id, id) 사용
    @Query("""
            select l from TokenLedger l
            where l.walletId = :walletId and (:cursorId is null or l.id < :cursorId)
            order by l.id desc
            """)
    List<TokenLedger> findPage(@Param("walletId") long walletId, @Param("cursorId") Long cursorId, Limit limit);
}
