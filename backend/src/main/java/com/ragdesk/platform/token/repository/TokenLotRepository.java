package com.ragdesk.platform.token.repository;

import com.ragdesk.platform.token.entity.TokenLot;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TokenLotRepository extends JpaRepository<TokenLot, Long> {
}
