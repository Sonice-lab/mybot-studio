package com.ragdesk.platform.payment.repository;

import com.ragdesk.platform.payment.entity.PgEvent;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PgEventRepository extends JpaRepository<PgEvent, Long> {

    Optional<PgEvent> findByProviderEventKey(String providerEventKey);
}
