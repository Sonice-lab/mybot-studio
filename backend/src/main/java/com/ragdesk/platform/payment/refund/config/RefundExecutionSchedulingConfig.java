package com.ragdesk.platform.payment.refund.config;

import com.ragdesk.platform.payment.refund.service.RefundExecutionRunner;
import com.ragdesk.platform.payment.refund.service.RefundReconcileRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

// 승인된 환불 실행 스케줄 (#31 4차): 서버 켜고 10초 뒤부터, 이전 실행이 끝나고 10초마다
// app.refund.execution.enabled=false면 스케줄을 켜지 않음 (테스트 프로필: 실행은 테스트가 직접 호출)
// 단일 인스턴스 전제. 여러 대여도 TX A의 요청 행 잠금으로 같은 건이 두 번 실행되지는 않음
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "app.refund.execution", name = "enabled", havingValue = "true", matchIfMissing = true)
class RefundExecutionSchedulingConfig {

    private final RefundExecutionRunner runner;
    private final RefundReconcileRunner reconcileRunner;

    RefundExecutionSchedulingConfig(RefundExecutionRunner runner, RefundReconcileRunner reconcileRunner) {
        this.runner = runner;
        this.reconcileRunner = reconcileRunner;
    }

    @Scheduled(initialDelayString = "PT10S", fixedDelayString = "PT10S")
    void executeApprovedRefunds() {
        runner.runOnce();
    }

    // 환불 대조 (#69): 서버 켜고 1분 뒤부터, 이전 대조가 끝나고 5분마다 (상세설계 "환불 대조")
    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT5M")
    void reconcileUnknownRefunds() {
        reconcileRunner.runOnce();
    }

}
