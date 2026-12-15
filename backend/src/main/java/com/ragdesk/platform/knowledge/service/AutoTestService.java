package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.knowledge.entity.GenerationRun;
import com.ragdesk.platform.knowledge.entity.TestReasonCode;
import com.ragdesk.platform.knowledge.entity.TestResult;
import com.ragdesk.platform.knowledge.entity.TestRun.QuestionSnapshot;
import com.ragdesk.platform.knowledge.repository.GenerationRunRepository;
import com.ragdesk.platform.knowledge.service.AutoTestJudge.Judgement;
import com.ragdesk.platform.knowledge.service.AutoTestTx.Started;
import com.ragdesk.platform.knowledge.service.HybridRetriever.SearchResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

// 생성 성공 뒤 자동 테스트 1회 (#45, 상세설계 7장)
// 트랜잭션 없음: 질문마다 검색(임베딩 외부 호출)을 DB 잠금 없이 하고, 상태 변경만 AutoTestTx의 짧은 트랜잭션으로
// LLM 답변 생성·서비스 토큰 차감 없음 (검색 평가만)
@Slf4j
@Service
@RequiredArgsConstructor
public class AutoTestService {

    private final AutoTestTx autoTestTx;
    private final HybridRetriever hybridRetriever;
    private final GenerationRunRepository generationRunRepository;
    private final Clock clock;

    // GenerationWorker가 생성 성공(작업 TESTING) 뒤 같은 백그라운드 스레드에서 부름
    // 어떤 오류도 밖으로 던지지 않음 → 생성 결과(이미 성공)에 영향 없음
    public void runAfterGeneration(Long generationRunId) {
        try {
            GenerationRun generation = generationRunRepository.findById(generationRunId).orElseThrow();
            run(generation.getJobId(), generation.getKnowledgeVersionId());
        } catch (RuntimeException e) {
            log.error("생성 실행 {} 뒤 자동 테스트 중 오류", generationRunId, e);
        }
    }

    void run(Long jobId, Long knowledgeVersionId) {
        Started started;
        try {
            started = autoTestTx.start(jobId, knowledgeVersionId);
        } catch (BusinessException e) {
            log.info("작업 {} 자동 테스트 준비 불가 → TEST_FAILED ({})", jobId, e.errorCode());
            autoTestTx.markNotReady(jobId);
            return;
        }
        execute(jobId, started);
    }

    // 운영자 재테스트 (API-05-06): 요청 트랜잭션에서 실행을 만들고, 커밋 뒤 AutoTestDispatcher가 백그라운드에서 이어서 채점
    // - 담당 운영자가 아니면 409, 작업이 TEST_FAILED·INSPECTION이 아니거나 질문이 준비되지 않았으면 409
    public Started retest(LoginUser loginUser, Long jobId) {
        return autoTestTx.retest(loginUser, jobId);
    }

    // 시작된 실행의 질문을 하나씩 검색·판정하고 결과를 저장 (생성 뒤 자동 실행과 재테스트가 같이 씀)
    void execute(Long jobId, Started started) {
        List<TestResult> results = new ArrayList<>();
        for (QuestionSnapshot q : started.questions()) {
            SearchResult found;
            try {
                found = hybridRetriever.search(started.knowledgeVersionId(), started.settingId(), q.text());
            } catch (RuntimeException e) {
                // 검색 장애는 품질 불합격과 구분: 실행 자체를 FAILED로 (질문 원문은 로그에 남기지 않음)
                log.warn("자동 테스트 {} 질문 {} 검색 오류", started.testRunId(), q.questionId(), e);
                results.add(result(started.testRunId(), q, new Judgement(TestReasonCode.SEARCH_ERROR, false), null));
                autoTestTx.fail(jobId, started.testRunId(), results);
                return;
            }
            results.add(result(started.testRunId(), q, AutoTestJudge.judge(q.kind(), q.expectedPages(), found), evidence(found)));
        }
        autoTestTx.finish(jobId, started.testRunId(), results);
    }

    private TestResult result(Long testRunId, QuestionSnapshot q, Judgement j, List<TestResult.Evidence> evidence) {
        return TestResult.builder()
            .testRunId(testRunId).questionId(q.questionId()).questionSnapshot(q.text())
            .reasonCode(j.code()).expectedPagesSnapshot(q.expectedPages()).kind(q.kind())
            .passed(j.passed()).evidence(evidence).now(clock.instant())
            .build();
    }

    // score는 최종 순위 점수(RRF). 본문은 넣지 않고 청크 id로 찾음
    private static List<TestResult.Evidence> evidence(SearchResult found) {
        return found.chunks().stream()
            .map(c -> new TestResult.Evidence(c.chunkId(), c.pageStart(), c.pageEnd(), c.score()))
            .toList();
    }
}
