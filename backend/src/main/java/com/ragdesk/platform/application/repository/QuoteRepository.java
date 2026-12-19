package com.ragdesk.platform.application.repository;

import com.ragdesk.platform.application.entity.Quote;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.application.entity.QuoteStatus;
import java.time.Instant;

public interface QuoteRepository extends JpaRepository<Quote, Long> {

    boolean existsByJobId(Long jobId);
    boolean existsByIdAndJobId(Long id, Long jobId);

    List<Quote> findByJobIdOrderByCreatedAtDescIdDesc(Long jobId);

    @Query("select quote.jobId from Quote quote where quote.id = :quoteId")
    Optional<Long> findJobIdByQuoteId(@Param("quoteId") Long quoteId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select quote from Quote quote where quote.id = :quoteId")
    Optional<Quote> findByIdForUpdate(@Param("quoteId") Long quoteId);

    @Query("""
        select quote.id
        from Quote quote, ProductionJob job
        where job.id = quote.jobId
          and job.currentQuoteId = quote.id
          and job.status = :jobStatus
          and quote.status in :quoteStatuses
          and quote.expiresAt <= :now
        order by quote.expiresAt asc, quote.id asc
        """)
    List<Long> findExpiryCandidateIds(
        @Param("jobStatus") ProductionJobStatus jobStatus,
        @Param("quoteStatuses") List<QuoteStatus> quoteStatuses,
        @Param("now") Instant now
    );
}
