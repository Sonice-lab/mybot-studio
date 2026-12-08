package com.ragdesk.platform.token.repository;

import com.ragdesk.platform.token.entity.TokenLedger;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TokenLedgerRepository extends JpaRepository<TokenLedger, Long> {
}
