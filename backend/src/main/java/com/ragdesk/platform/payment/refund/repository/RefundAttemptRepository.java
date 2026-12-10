package com.ragdesk.platform.payment.refund.repository;

import com.ragdesk.platform.payment.refund.entity.RefundAttempt;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RefundAttemptRepository extends JpaRepository<RefundAttempt, Long> {
}
