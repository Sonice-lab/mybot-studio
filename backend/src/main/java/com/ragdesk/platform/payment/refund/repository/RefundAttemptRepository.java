package com.ragdesk.platform.payment.refund.repository;

import com.ragdesk.platform.payment.refund.entity.RefundAttempt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface RefundAttemptRepository extends JpaRepository<RefundAttempt, Long> {

    // 재시도 (#69): 항목의 마지막 시도 번호 (없으면 0) → 다음 시도는 +1 (UK item_id·attempt)
    @Query("select coalesce(max(a.attempt), 0) from RefundAttempt a where a.itemId = :itemId")
    int findLastAttempt(@Param("itemId") long itemId);

    // 대조 (#69): 항목의 마지막 시도
    Optional<RefundAttempt> findFirstByItemIdOrderByAttemptDesc(Long itemId);
}
