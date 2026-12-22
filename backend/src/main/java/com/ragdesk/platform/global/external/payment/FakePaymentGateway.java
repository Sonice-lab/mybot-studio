package com.ragdesk.platform.global.external.payment;

import java.time.Instant;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

// 로컬·테스트용 가짜 PG. 승인하면 항상 성공하고, 결과를 메모리에 기억해 getPayment로 다시 조회됨
// 실패·미확정 상황을 테스트할 때는 setPayment로 원하는 결과를 미리 넣어 둠
// shortcut: 서버를 재시작하면 기록이 사라짐, 로컬 개발용이라 충분
@Component
@Profile({"local", "test"})
public class FakePaymentGateway implements PaymentGateway {

    // 웹훅 서명 검증을 통과시키는 헤더 값 (로컬 Fake 웹훅 호출용)
    public static final String VALID_SIGNATURE = "fake-valid-signature";

    private final Map<String, PgPayment> payments = new ConcurrentHashMap<>();
    // 환불 대조 (#69): 성공한 환불 누적액. 조회 실패로 답할 결제 ID
    private final Map<String, Long> cancelledAmounts = new ConcurrentHashMap<>();
    private final Set<String> cancelledLookupFailures = ConcurrentHashMap.newKeySet();

    @Override
    public PgPayment getPayment(String paymentId) {
        // 승인 전이거나 모르는 결제는 미확정으로 답함 (실제 PG도 확정 전에는 성공을 주지 않음)
        return payments.getOrDefault(paymentId, new PgPayment(paymentId, PgStatus.PENDING, 0, "KRW"));
    }

    @Override
    public PgPayment confirm(String paymentId, long amount, String paymentToken) {
        return payments.computeIfAbsent(paymentId, id -> new PgPayment(
            id, PgStatus.SUCCEEDED, amount, "KRW", "fake-tx-" + id, Instant.now()
        ));
    }

    @Override
    public PgRefund refund(String paymentId, long amount, String reason) {
        cancelledAmounts.merge(paymentId, amount, Long::sum); // 부분 환불도 누적해 대조 조회에 반영
        return new PgRefund(paymentId, PgStatus.SUCCEEDED, amount);
    }

    @Override
    public OptionalLong getCancelledAmount(String paymentId) {
        if (cancelledLookupFailures.contains(paymentId)) {
            return OptionalLong.empty();
        }
        return OptionalLong.of(cancelledAmounts.getOrDefault(paymentId, 0L));
    }

    @Override
    public boolean verifyWebhook(String rawBody, Map<String, String> headers) {
        return VALID_SIGNATURE.equals(headers.get("webhook-signature"));
    }

    // 테스트에서 실패·미확정·금액 불일치 결과를 만들 때 사용
    public void setPayment(PgPayment payment) {
        payments.put(payment.paymentId(), payment);
    }

    // 테스트: PG에서는 환불됐지만 우리 서버가 응답을 받지 못한 상황 (대조로 성공을 찾아야 함)
    public void recordCancelled(String paymentId, long amount) {
        cancelledAmounts.merge(paymentId, amount, Long::sum);
    }

    // 테스트: 대조 조회가 실패하는 상황
    public void failCancelledLookup(String paymentId) {
        cancelledLookupFailures.add(paymentId);
    }

}
