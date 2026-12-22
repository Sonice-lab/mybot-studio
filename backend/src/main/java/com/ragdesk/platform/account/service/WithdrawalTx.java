package com.ragdesk.platform.account.service;

import com.ragdesk.platform.account.auth.LoginSessionService;
import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.entity.MemberStatus;
import com.ragdesk.platform.account.repository.MemberRepository;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.token.service.TokenForfeitService;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

// 회원 탈퇴 트랜잭션 (#70, API-02-09, BR-ACC-02)
// 잠금 순서: workspace → member → bot(ID 순) → wallet → lot → session (상세설계 16장 + 회원·세션 위치)
// READ_COMMITTED: 챗봇을 잠근 뒤 다시 확인하는 조건(작업·환불·충전)을, 잠그기 전 스냅샷이 아니라 최신 커밋 값으로 읽기 위해
@Service
public class WithdrawalTx {

    private final AccountService accountService;
    private final MemberRepository memberRepository;
    private final ChatbotService chatbotService;
    private final WithdrawalEligibilityService eligibilityService;
    private final TokenForfeitService tokenForfeitService;
    private final LoginSessionService loginSessionService;
    private final Clock clock;

    public WithdrawalTx(AccountService accountService, MemberRepository memberRepository,
                        ChatbotService chatbotService, WithdrawalEligibilityService eligibilityService,
                        TokenForfeitService tokenForfeitService, LoginSessionService loginSessionService,
                        Clock clock) {
        this.accountService = accountService;
        this.memberRepository = memberRepository;
        this.chatbotService = chatbotService;
        this.eligibilityService = eligibilityService;
        this.tokenForfeitService = tokenForfeitService;
        this.loginSessionService = loginSessionService;
        this.clock = clock;
    }

    // 신청을 기록하고, 막는 조건이 없으면 이어서 완료. 완료했으면 true
    // false = 막는 조건이 남음: 신청(WITHDRAWAL_REQUESTED)만 커밋됨 → 정리 후 다시 요청하면 완료
    // 예외를 던지지 않고 false를 돌려주는 이유: 던지면 신청 기록까지 롤백됨
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean withdraw(long memberId, long workspaceId) {
        accountService.lockWorkspace(workspaceId); // 신규 제작 신청(workspace → member)과 한 줄로
        Member member = memberRepository.findByIdForUpdate(memberId) // 충전 주문(회원 공유 잠금)과 한 줄로
            .orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHENTICATED));
        Instant now = clock.instant();
        if (member.getStatus() == MemberStatus.ACTIVE) {
            member.requestWithdrawal(now);
        } else if (member.getStatus() != MemberStatus.WITHDRAWAL_REQUESTED) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE); // 이미 탈퇴 완료(동시 요청 두 번째) 등
        }

        // 챗봇을 모두 잠근 뒤 조건 재확인: 환불 신청·결제 확정은 챗봇을 먼저 잠그므로 이 사이에 끼어들지 못함
        List<Long> botIds = chatbotService.findOwnedBotIds(workspaceId).stream().sorted().toList();
        botIds.forEach(chatbotService::lockBot);
        if (!eligibilityService.evaluate(workspaceId).eligible()) {
            return false;
        }

        chatbotService.deactivateAllForWithdrawal(workspaceId); // 모든 챗봇 WITHDRAWN (설치 코드 차단)
        botIds.forEach(tokenForfeitService::forfeitAll);        // 챗봇마다 지갑 → 묶음
        member.completeWithdrawal(now);
        loginSessionService.revokeCurrent(memberId);            // 기존 Access·Refresh Token과 STOMP 차단
        return true;
    }
}
