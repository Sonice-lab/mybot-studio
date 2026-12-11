package com.ragdesk.platform.support.repository;

import com.ragdesk.platform.support.entity.SupportAssignment;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SupportAssignmentRepository
    extends JpaRepository<SupportAssignment, Long> {
}
