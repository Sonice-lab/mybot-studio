package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.application.entity.ProductionJob;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.application.entity.Submission;
import com.ragdesk.platform.application.repository.ProductionJobRepository;
import com.ragdesk.platform.application.repository.SubmissionRepository;
import com.ragdesk.platform.application.service.JobAdminNotifier;
import com.ragdesk.platform.application.service.ProductionJobGenerationService;
import com.ragdesk.platform.application.service.ProductionJobTestQueryService;
import com.ragdesk.platform.application.service.ProductionJobTestQueryService.TestStartContext;
import com.ragdesk.platform.chatbot.entity.BotSetting;
import com.ragdesk.platform.chatbot.repository.BotSettingRepository;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.knowledge.entity.GenerationRun;
import com.ragdesk.platform.knowledge.entity.GenerationRunStatus;
import com.ragdesk.platform.knowledge.entity.KnowledgeVersion;
import com.ragdesk.platform.knowledge.entity.TestResult;
import com.ragdesk.platform.knowledge.entity.TestRun;
import com.ragdesk.platform.knowledge.entity.TestRunStatus;
import com.ragdesk.platform.knowledge.repository.GenerationRunRepository;
import com.ragdesk.platform.knowledge.repository.KnowledgeVersionRepository;
import com.ragdesk.platform.knowledge.repository.TestResultRepository;
import com.ragdesk.platform.knowledge.repository.TestRunRepository;
import com.ragdesk.platform.knowledge.service.AutoTestJudge.Summary;
import com.ragdesk.platform.notification.service.NotificationType;
import com.ragdesk.platform.support.service.RoomAssignmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

// 자동 테스트의 짧은 트랜잭션들 (#45). 검색(외부 임베딩 호출)은 이 밖의 AutoTestService에서
// 메서드 하나 = 트랜잭션 하나. 잠금 순서는 항상 작업 → 실행 (질문 수정 #57과 같은 순서)
@Service
@RequiredArgsConstructor
@Transactional
public class AutoTestTx {

    // shortcut: 후보 설정이 없을 때 만드는 기본값. 검수 설정 화면이 생기면 운영자가 바꿈
    private static final String DEFAULT_COLOR = "#2563EB";
    private static final String DEFAULT_RETRIEVAL_CONFIG = "{}"; // 지금은 HybridRetriever 상수를 씀

    private final ProductionJobTestQueryService productionJobTestQueryService;
    private final ProductionJobGenerationService productionJobGenerationService;
    private final ProductionJobRepository productionJobRepository;
    private final SubmissionRepository submissionRepository;
    private final TestQuestionService testQuestionService;
    private final KnowledgeVersionRepository knowledgeVersionRepository;
    private final BotSettingRepository botSettingRepository;
    private final TestRunRepository testRunRepository;
    private final TestResultRepository testResultRepository;
    private final GenerationRunRepository generationRunRepository;
    private final RoomAssignmentService roomAssignmentService;
    private final ApplicationEventPublisher eventPublisher;
    private final JobAdminNotifier jobAdminNotifier;
    private final Clock clock;

    public record Started(Long testRunId, Long knowledgeVersionId, Long settingId, List<TestRun.QuestionSnapshot> questions) {}

    // 작업 잠금 → 질문 스냅샷 → 실행 저장(RUNNING)
    // - 작업이 TESTING이 아니거나, 후보가 현재 제출본 것이 아니거나, 질문이 준비되지 않았으면 INVALID_STATE → 아무것도 저장 안 됨
    public Started start(Long jobId, Long knowledgeVersionId) {
        TestStartContext ctx = productionJobTestQueryService.lockAndReadForTestStart(jobId);
        KnowledgeVersion version = knowledgeVersionRepository.findById(knowledgeVersionId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        if (ctx.status() != ProductionJobStatus.TESTING || !version.getSubmissionId().equals(ctx.currentSubmissionId())) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        // 켜진 고객 질문 5개 미만·기대 페이지 누락·범위 밖 2개 아님 → INVALID_STATE (테스트 준비 불가)
        List<TestRun.QuestionSnapshot> questions = testQuestionService.findForTest(ctx.currentSubmissionId()).stream()
            .map(q -> new TestRun.QuestionSnapshot(q.getId(), q.getKind(), q.getText(), q.getExpectedPages()))
            .toList();
        Long settingId = ctx.candidateSettingId() != null ? ctx.candidateSettingId() : createDefaultSetting(ctx);

        TestRun run = TestRun.builder()
            .jobId(jobId).knowledgeVersionId(knowledgeVersionId).settingId(settingId)
            .questionRevision(ctx.questionRevision()).questionSetSnapshot(questions)
            .failedPages(version.getFailedPages()).totalPages(ctx.pageCount()).now(clock.instant())
            .build();
        run.start(clock.instant());
        testRunRepository.save(run);
        return new Started(run.getId(), knowledgeVersionId, settingId, questions);
    }

    // 운영자 재테스트 (API-05-06): 담당 확인 → 작업 TESTING → 최신 후보로 실행 시작. 커밋 뒤 채점은 AutoTestDispatcher가
    // 잠금 순서는 질문 수정(#57)과 같은 상담방 → 작업 → 제출본
    // - 실패하면 전부 롤백 (작업 상태도 그대로) → 운영자는 409를 받고 질문을 고친 뒤 다시 누름
    public Started retest(LoginUser loginUser, Long jobId) {
        Long roomId = productionJobRepository.findRoomIdByJobId(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        roomAssignmentService.claimForAction(loginUser, roomId);
        productionJobGenerationService.markRetesting(jobId); // TEST_FAILED·INSPECTION → TESTING, 아니면 INVALID_STATE
        // 아래 시작 조회가 작업을 refresh로 다시 읽어서, 바꾼 상태를 먼저 DB에 보냄 (안 하면 TESTING이 사라짐)
        productionJobRepository.flush();

        // 후보 지식 = 이 작업의 가장 최근 생성 실행이 만든 버전 (성공한 것만)
        GenerationRun latest = generationRunRepository.findPage(jobId, null, Limit.of(1)).stream().findFirst()
            .filter(g -> g.getStatus() == GenerationRunStatus.SUCCEEDED)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.INVALID_STATE));
        Started started = start(jobId, latest.getKnowledgeVersionId());
        eventPublisher.publishEvent(new AutoTestQueued(jobId, started));
        return started;
    }

    // 테스트를 시작할 수 없을 때: 실행 없이 작업만 TEST_FAILED → 운영자가 질문을 고치고 재테스트
    public void markNotReady(Long jobId) {
        ProductionJob job = lockJob(jobId);
        if (job.getStatus() == ProductionJobStatus.TESTING) {
            productionJobGenerationService.markTestFailed(jobId);
        }
    }

    // 끝까지 채점함: 결과 저장 + 집계 + 작업 INSPECTION(합격) 또는 TEST_FAILED(불합격)
    // - 실행이 이미 끝났으면(재기동 복구 등) 아무것도 안 함
    // - 그 사이 작업이 TESTING이 아니게 됐으면(환불 등) 실행만 실패로 끝냄
    public void finish(Long jobId, Long testRunId, List<TestResult> results) {
        ProductionJob job = lockJob(jobId);
        TestRun run = lockRun(testRunId);
        if (run.getStatus() != TestRunStatus.RUNNING) {
            return;
        }
        testResultRepository.saveAll(results);
        if (job.getStatus() != ProductionJobStatus.TESTING) {
            run.fail(clock.instant());
            return;
        }
        Summary summary = AutoTestJudge.summarize(results, run.getFailedPages(), run.getTotalPages());
        run.complete(summary.customerTotal(), summary.customerPass(), summary.outsidePass(), summary.passed(), clock.instant());
        if (summary.passed()) {
            productionJobGenerationService.markInspection(jobId);
            // 운영자에게 검수 대기 알림 (테스트 실행마다 1건)
            jobAdminNotifier.notifyAssignedOrAll(
                jobId,
                "INSPECTION_READY:testrun:" + testRunId,
                NotificationType.INSPECTION_READY,
                "자동 테스트를 통과했습니다. 검수를 진행해 주세요."
            );
        } else {
            productionJobGenerationService.markTestFailed(jobId);
        }
    }

    // 끝내지 못함(검색 오류·재기동): 실행 FAILED + 작업 TEST_FAILED. 승인 근거가 될 수 없음
    // - 실행이 이미 끝났으면 아무것도 안 함
    public void fail(Long jobId, Long testRunId, List<TestResult> results) {
        ProductionJob job = lockJob(jobId);
        TestRun run = lockRun(testRunId);
        if (run.getStatus() != TestRunStatus.QUEUED && run.getStatus() != TestRunStatus.RUNNING) {
            return;
        }
        testResultRepository.saveAll(results);
        run.fail(clock.instant());
        if (job.getStatus() == ProductionJobStatus.TESTING) {
            productionJobGenerationService.markTestFailed(jobId);
        }
    }

    // 커밋 뒤 이벤트 처리 중(같은 스레드)에 실패로 끝낼 때. 끝난 트랜잭션에 끼지 않게 새 트랜잭션으로
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failAfterCommit(Long jobId, Long testRunId) {
        fail(jobId, testRunId, List.of());
    }

    // 후보 설정이 비어 있으면 제출본의 사이트명·문의처로 기본 설정을 만들고 작업의 후보로 지정 (수현 님과 합의, #200)
    private Long createDefaultSetting(TestStartContext ctx) {
        Submission submission = submissionRepository.findById(ctx.currentSubmissionId())
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        String siteName = submission.getSiteName();
        BotSetting setting = botSettingRepository.save(new BotSetting(
            ctx.botId(), truncate(siteName + " 챗봇", 100), siteName,
            submission.getContactText(), submission.getContactUrl(),
            "안녕하세요. " + siteName + " 챗봇입니다. 궁금한 점을 물어보세요.", DEFAULT_COLOR,
            botSettingRepository.findMaxRevision(ctx.botId()) + 1, DEFAULT_RETRIEVAL_CONFIG, clock.instant()));
        lockJob(ctx.jobId()).changeCandidateSetting(setting.getId());
        return setting.getId();
    }

    private ProductionJob lockJob(Long jobId) {
        return productionJobRepository.findByIdForUpdate(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
    }

    private TestRun lockRun(Long testRunId) {
        return testRunRepository.findByIdForUpdate(testRunId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
