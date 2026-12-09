package com.ragdesk.platform.token.repository;

import java.util.Optional;

import com.ragdesk.platform.token.entity.TokenWallet;
import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TokenWalletRepository extends JpaRepository<TokenWallet, Long> {

    // SELECT ... FOR UPDATE (UK bot_id). 잠금 순서 bot → wallet → lot (상세설계 16장)
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from TokenWallet w where w.botId = :botId")
    Optional<TokenWallet> findByBotIdForUpdate(@Param("botId") long botId);

    // 화면 조회용 (잠금 없음)
    Optional<TokenWallet> findByBotId(long botId);
}
