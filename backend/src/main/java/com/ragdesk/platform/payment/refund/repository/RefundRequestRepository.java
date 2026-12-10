package com.ragdesk.platform.payment.refund.repository;

import com.ragdesk.platform.payment.refund.entity.RefundRequest;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface RefundRequestRepository extends JpaRepository<RefundRequest, Long> {

    // 같은 신청이 두 번 들어왔는지 확인 (UK request_key)
    Optional<RefundRequest> findByRequestKey(String requestKey);
}
