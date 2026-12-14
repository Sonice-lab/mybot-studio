package com.ragdesk.platform.knowledge.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.global.error.BusinessException;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

// TestRun 상태 변경 규칙만 확인 (Spring·DB 없음, #45)
class TestRunTest {

    private static final Instant T0 = Instant.parse("2026-12-14T00:00:00Z");
    private static final Instant T1 = T0.plusSeconds(10);

    private static TestRun newRun() {
        return TestRun.builder()
                .jobId(1L).knowledgeVersionId(2L).settingId(3L).questionRevision(1)
                .questionSetSnapshot(List.of(
                        new TestRun.QuestionSnapshot(10L, TestQuestionKind.CUSTOMER, "환불은 언제 되나요?", List.of(3))))
                .failedPages(0).totalPages(10).now(T0)
                .build();
    }

    @Test
    void 처음엔_대기이고_진행_슬롯을_차지한다() {
        TestRun run = newRun();

        assertThat(run.getStatus()).isEqualTo(TestRunStatus.QUEUED);
        assertThat(run.getRunningSlot()).isEqualTo(1);
        assertThat(run.getPassed()).isNull();
    }

    @Test
    void 끝까지_돌면_SUCCEEDED이고_불합격도_기록된다() {
        TestRun run = newRun();
        run.start(T1);

        run.complete(5, 3, 2, false, T1);

        assertThat(run.getStatus()).isEqualTo(TestRunStatus.SUCCEEDED);
        assertThat(run.getPassed()).isFalse();
        assertThat(run.getCustomerPass()).isEqualTo(3);
        assertThat(run.getRunningSlot()).isNull();
        assertThat(run.getUpdatedAt()).isEqualTo(T1);
    }

    @Test
    void 실행_중_실패하면_FAILED이고_합격_여부는_모름() {
        TestRun run = newRun();
        run.start(T1);

        run.fail(T1);

        assertThat(run.getStatus()).isEqualTo(TestRunStatus.FAILED);
        assertThat(run.getPassed()).isNull();
        assertThat(run.getRunningSlot()).isNull();
    }

    @Test
    void 시작_전에도_실패_처리할_수_있다() {
        TestRun run = newRun();

        run.fail(T1);

        assertThat(run.getStatus()).isEqualTo(TestRunStatus.FAILED);
    }

    @Test
    void 시작하지_않은_실행은_완료할_수_없다() {
        TestRun run = newRun();

        assertThatThrownBy(() -> run.complete(5, 5, 2, true, T1)).isInstanceOf(BusinessException.class);
    }

    @Test
    void 이미_시작한_실행은_다시_시작할_수_없다() {
        TestRun run = newRun();
        run.start(T1);

        assertThatThrownBy(() -> run.start(T1)).isInstanceOf(BusinessException.class);
    }

    @Test
    void 끝난_실행은_실패로_바꿀_수_없다() {
        TestRun run = newRun();
        run.start(T1);
        run.complete(5, 5, 2, true, T1);

        assertThatThrownBy(() -> run.fail(T1)).isInstanceOf(BusinessException.class);
    }
}
