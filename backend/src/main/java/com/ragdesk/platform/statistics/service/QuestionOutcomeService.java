package com.ragdesk.platform.statistics.service;

import com.ragdesk.platform.statistics.entity.QuestionOutcome;
import com.ragdesk.platform.statistics.entity.QuestionOutcome.Outcome;
import com.ragdesk.platform.statistics.repository.QuestionOutcomeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

// 방문자 질문 결과 기록 계약 (#49) — 부르는 곳: QuestionFacade
// 호출 조건: 부르는 쪽 트랜잭션 안에서, chatbotService.lockBot(botId) 뒤에
//   → 토큰 예약·정산과 결과 기록이 함께 커밋·롤백되고, 같은 챗봇 질문이 차례로 처리돼 UK 충돌이 나지 않음
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class QuestionOutcomeService {

    private final QuestionOutcomeRepository questionOutcomeRepository;
    private final Clock clock;

    // 이미 처리한 요청인지 (같은 requestKey 재요청 → 409, 재차감 금지)
    public boolean exists(Long botId, String requestKey) {
        return questionOutcomeRepository.existsByBotIdAndRequestKey(botId, requestKey);
    }

    // 요청당 1건. 같은 챗봇+requestKey로 다시 부르면 아무것도 하지 않음
    // knowledgeVersionId·settingId: 예약 때 고정한 활성 값 (없으면 null)
    public void recordOnce(Long botId, String requestKey, Outcome outcome, Long knowledgeVersionId, Long settingId) {
        if (exists(botId, requestKey)) {
            return;
        }
        questionOutcomeRepository.save(
            new QuestionOutcome(botId, requestKey, outcome, knowledgeVersionId, settingId, clock.instant()));
    }
}
