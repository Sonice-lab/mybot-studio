package com.ragdesk.platform.application.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.account.service.MemberProfile;
import com.ragdesk.platform.application.repository.ProductionJobRepository;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

// 운영자 알림 문구에 붙일 "누구의 어떤 작업인지" 표시 (예: "홍길동 · 제작 #51")
// - 같은 종류의 알림이 여러 건 쌓여도 운영자가 어떤 건인지 구분할 수 있게 함
// - 읽기만 함: 호출자의 트랜잭션 안에서 부르고, 잠그지 않음
// - 이름이 없는 회원(프로필 미입력·탈퇴)은 "고객"으로 표시
@Component
@RequiredArgsConstructor
public class JobNotificationLabeler {

    private static final String FALLBACK_NAME = "고객";

    private final ProductionJobRepository productionJobRepository;
    private final ChatbotService chatbotService;
    private final AccountService accountService;

    // 작업 ID만 알 때 (작업이 없으면 이름 없이 번호만)
    public String label(Long jobId) {
        return productionJobRepository.findById(jobId)
            .map(job -> label(jobId, job.getBotId()))
            .orElse("제작 #" + jobId);
    }

    // 작업 ID와 챗봇 ID를 이미 알 때
    public String label(Long jobId, Long botId) {
        return customerName(botId) + " · 제작 #" + jobId;
    }

    private String customerName(Long botId) {
        Long workspaceId = chatbotService.findWorkspaceId(botId);
        if (workspaceId == null) {
            return FALLBACK_NAME;
        }
        Long ownerId = accountService.requireWorkspaceOwnerId(workspaceId);
        MemberProfile profile = accountService.findMemberProfiles(List.of(ownerId)).get(ownerId);
        if (profile == null || profile.name() == null || profile.name().isBlank()) {
            return FALLBACK_NAME;
        }
        return profile.name();
    }
}
