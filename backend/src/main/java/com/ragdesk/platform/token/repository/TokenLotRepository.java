package com.ragdesk.platform.token.repository;

import com.ragdesk.platform.token.entity.TokenLot;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TokenLotRepository extends JpaRepository<TokenLot, Long> {

    // 같은 지급이 이미 됐는지 (UK grant_key)
    boolean existsByGrantKey(String grantKey);
}
