package com.ragdesk.platform.account.service;

import java.time.Clock;
import java.time.Instant;

import com.ragdesk.platform.account.AccountErrorCode;
import com.ragdesk.platform.account.dto.ProfileUpdateRequest;
import com.ragdesk.platform.account.dto.MemberView;
import com.ragdesk.platform.account.dto.ProfileRequest;
import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.entity.MemberStatus;
import com.ragdesk.platform.account.entity.Workspace;
import com.ragdesk.platform.account.repository.MemberRepository;
import com.ragdesk.platform.account.repository.WorkspaceRepository;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 필수정보 입력 + 워크스페이스 생성 (API-02-05, AC-37, F-ACC-003)
// 같은 회원의 동시 요청은 회원 행 잠금으로 한 줄로 세움 → 두 번 눌러도 워크스페이스 1개, 둘 다 성공
@Service
public class ProfileService {

    private final MemberRepository memberRepository;
    private final WorkspaceRepository workspaceRepository;
    private final Clock clock;

    public ProfileService(MemberRepository memberRepository, WorkspaceRepository workspaceRepository, Clock clock) {
        this.memberRepository = memberRepository;
        this.workspaceRepository = workspaceRepository;
        this.clock = clock;
    }

    @Transactional
    public MemberView completeProfile(LoginUser loginUser, ProfileRequest request) {
        if (loginUser.role() != Role.CLIENT) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN); // 운영자 → 403, 워크스페이스 안 생김
        }
        Member member = memberRepository.findByIdForUpdate(loginUser.id()) // 여기서 같은 회원의 다른 요청은 대기
            .orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHENTICATED));
        if (member.getRole() != loginUser.role()) {
            throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
        }

        if (member.getStatus() == MemberStatus.PROFILE_REQUIRED) {
            Instant now = clock.instant();
            member.completeProfile(request.email().trim(), request.name().trim(), request.phone().trim(), now);
            workspaceRepository.save(Workspace.createFor(member, now));
        } else if (!member.getStatus().canUseService()) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN);
        }
        // 이미 ACTIVE면 바꾸지 않고 현재 상태를 돌려줌 (두 번째 클릭). 정보 수정은 P1 #70

        Long workspaceId = workspaceRepository.findByMemberId(member.getId())
            .orElseThrow(() -> new BusinessException(CommonErrorCode.INVALID_STATE))
            .getId();
        return MemberView.of(member, workspaceId);
    }

    // 회원정보 수정 (API-02-07, F-ACC-005). 보낸 칸만 바꿈
    // 같은 회원이 동시에 수정하면 나중 요청이 이김 (워크스페이스 생성처럼 중복 위험이 없어 잠금 안 함)
    @Transactional
    public MemberView updateProfile(LoginUser loginUser, ProfileUpdateRequest request) {
        if (loginUser.role() != Role.CLIENT) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN); // 운영자 정보는 사전 등록으로 관리
        }
        Member member = memberRepository.findById(loginUser.id())
            .orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHENTICATED));
        if (member.getRole() != loginUser.role()) {
            throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
        }
        if (member.getStatus() == MemberStatus.PROFILE_REQUIRED) {
            throw new BusinessException(AccountErrorCode.PROFILE_REQUIRED); // 프론트가 P04로 보냄
        }
        if (!member.getStatus().canUseService()) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN);
        }

        member.updateProfile(trimOrNull(request.email()), trimOrNull(request.name()),
            trimOrNull(request.phone()), clock.instant());
        // 읽어 온 회원이라 save 없이 커밋 때 저장됨 (변경 감지)

        Long workspaceId = workspaceRepository.findByMemberId(member.getId()).map(Workspace::getId).orElse(null);
        return MemberView.of(member, workspaceId);
    }

    private static String trimOrNull(String value) {
        return value == null ? null : value.trim();
    }

    // GET /me: 필수정보 미입력(PROFILE_REQUIRED)도 200 — 프론트가 status를 보고 P04로 보내야 하므로
    // 그래서 AccountService.requireActiveMember(PROFILE_REQUIRED면 403)를 쓰지 않고 따로 판단
    @Transactional(readOnly = true)
    public MemberView getMe(LoginUser loginUser) {
        Member member = memberRepository.findById(loginUser.id())
            .orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHENTICATED));
        if (member.getRole() != loginUser.role()) {
            throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
        }
        MemberStatus status = member.getStatus();
        if (status != MemberStatus.PROFILE_REQUIRED && !status.canUseService()) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN);
        }
        Long workspaceId = workspaceRepository.findByMemberId(member.getId()).map(Workspace::getId).orElse(null);
        return MemberView.of(member, workspaceId);
    }
}
