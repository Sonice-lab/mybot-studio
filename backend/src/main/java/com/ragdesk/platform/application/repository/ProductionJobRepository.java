package com.ragdesk.platform.application.repository;

import com.ragdesk.platform.application.entity.ProductionJob;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductionJobRepository extends JpaRepository<ProductionJob, Long> {
}
