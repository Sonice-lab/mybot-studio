package com.ragdesk.platform.payment.repository;

import com.ragdesk.platform.payment.entity.PaymentOrder;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentOrderRepository extends JpaRepository<PaymentOrder, Long> {

    Optional<PaymentOrder> findByPgPaymentId(String pgPaymentId);
}
