package com.ragdesk.platform.application.service;

import com.ragdesk.platform.application.repository.ProductionJobRepository;
import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * #39 결제 조회에서 환불 자격을 판단하는 데 필요한 제작 작업 정보를 제공한다.
 *
 * <p>결제 ID에 정확히 한 건의 제작 작업이 연결된 경우에만 정보를 반환한다.
 * 호출자는 소유권 검증을 끝낸 결제 ID를 전달한다.
 */
@Service
@Transactional(readOnly = true)
public class ProductionJobRefundQueryService {

    private final ProductionJobRepository jobRepository;

    public ProductionJobRefundQueryService(ProductionJobRepository jobRepository) {
        this.jobRepository = jobRepository;
    }

    public Map<Long, JobFacts> findByPaymentIds(Collection<Long> paymentIds) {
        if (paymentIds.isEmpty()) {
            return Map.of();
        }

        return jobRepository.findPaidJobRefundFacts(paymentIds).stream()
            .collect(Collectors.toUnmodifiableMap(
                row -> row.getPaymentId(),
                row -> new JobFacts(row.getKind(), row.getStatus().name())
            ));
    }

    public record JobFacts(String kind, String status) {}
}
