package com.ragdesk.platform.token.repository;

import com.ragdesk.platform.token.entity.TokenWallet;

import org.springframework.data.jpa.repository.JpaRepository;

// 조회·잠금 메서드는 grant 구현 커밋에서 추가
public interface TokenWalletRepository extends JpaRepository<TokenWallet, Long> {
}
