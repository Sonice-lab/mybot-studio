package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.response.CursorPage;
import com.ragdesk.platform.knowledge.dto.TestResultView;
import com.ragdesk.platform.knowledge.dto.TestRunView;
import com.ragdesk.platform.knowledge.entity.TestRun;
import com.ragdesk.platform.knowledge.repository.TestResultRepository;
import com.ragdesk.platform.knowledge.repository.TestRunRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

// 자동 테스트 조회 (#45, API-05-03·04). 운영자 전용 (운영자 확인은 컨트롤러에서)
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TestRunQueryService {

    private static final int PAGE_SIZE = 30;

    private final TestRunRepository testRunRepository;
    private final TestResultRepository testResultRepository;

    // 작업의 실행 목록, 최신순. 없는 작업이어도 빈 목록 (생성 실행 목록 API-05-01과 같음)
    public CursorPage<TestRunView> list(Long jobId, String cursor) {
        Long cursorId = cursor == null ? null : decode(cursor);
        // 1건 더 읽어서 다음 페이지가 있는지 판단
        List<TestRun> rows = testRunRepository.findPage(jobId, cursorId, Limit.of(PAGE_SIZE + 1));
        boolean hasMore = rows.size() > PAGE_SIZE;
        List<TestRun> page = rows.subList(0, Math.min(rows.size(), PAGE_SIZE));
        String nextCursor = hasMore ? encode(page.getLast().getId()) : null;
        return new CursorPage<>(page.stream().map(run -> TestRunView.from(run, null)).toList(), nextCursor);
    }

    // 실행 1건 + 질문별 결과. 없으면 404
    public TestRunView detail(Long testRunId) {
        TestRun run = testRunRepository.findById(testRunId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        List<TestResultView> results = testResultRepository.findByTestRunIdOrderByIdAsc(testRunId).stream()
            .map(TestResultView::from).toList();
        return TestRunView.from(run, results);
    }

    // cursor: 마지막 항목 id를 Base64url로 감싼 불투명 문자열 (GenerationServiceImpl과 같은 형식)
    private static String encode(long id) {
        return Base64.getUrlEncoder().withoutPadding()
            .encodeToString(Long.toString(id).getBytes(StandardCharsets.UTF_8));
    }

    private static long decode(String cursor) {
        try {
            long id = Long.parseLong(new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8));
            if (id < 1) {
                throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
            }
            return id;
        } catch (IllegalArgumentException e) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
    }
}
