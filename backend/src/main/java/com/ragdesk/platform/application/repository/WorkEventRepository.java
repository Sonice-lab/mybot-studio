package com.ragdesk.platform.application.repository;

import com.ragdesk.platform.application.entity.WorkEvent;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkEventRepository extends JpaRepository<WorkEvent, Long> {
}
