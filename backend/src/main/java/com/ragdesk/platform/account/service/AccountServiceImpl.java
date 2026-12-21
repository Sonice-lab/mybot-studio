package com.ragdesk.platform.account.service;

import com.ragdesk.platform.account.AccountErrorCode;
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
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// AccountService 계약 구현 (#26). 판단 기준은 항상 DB의 현재 회원 상태 (토큰 내용만 믿지 않음)
@Service
@Transactional(readOnly = true)
class AccountServiceImpl implements AccountService {

    private final MemberRepository memberRepository;
    private final WorkspaceRepository workspaceRepository;

    AccountServiceImpl(MemberRepository memberRepository, WorkspaceRepository workspaceRepository) {
        this.memberRepository = memberRepository;
        this.workspaceRepository = workspaceRepository;
    }

    @Override
    public void requireActiveMember(LoginUser loginUser) {
        loadUsableMember(loginUser);
    }

    @Override
    public Long requireWorkspace(LoginUser loginUser) {
        if (loginUser.role() != Role.CLIENT) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN);
        }
        Member member = loadUsableMember(loginUser);
        // ACTIVE인데 워크스페이스가 없는 경우는 정상 흐름에 없음. 계약대로 PROFILE_REQUIRED로 안내
        return workspaceRepository.findByMemberId(member.getId())
            .map(Workspace::getId)
            .orElseThrow(() -> new BusinessException(AccountErrorCode.PROFILE_REQUIRED));
    }

    @Override
    public void requireActiveAdmin(LoginUser loginUser) {
        if (loginUser.role() != Role.ADMIN) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN);
        }
        loadUsableMember(loginUser);
    }

    // MANDATORY: 부르는 쪽 트랜잭션에 참여만 함. 트랜잭션 없이 부르면 즉시 예외 (잠금이 바로 풀리는 실수 방지)
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockWorkspace(Long workspaceId) {
        workspaceRepository.findByIdForUpdate(workspaceId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireNewWorkAllowed(LoginUser loginUser) {
        Member member = memberRepository.findByIdForShare(loginUser.id())
            .orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHENTICATED));
        MemberStatus status = member.getStatus();
        if (status == MemberStatus.WITHDRAWAL_REQUESTED || status == MemberStatus.WITHDRAWN) {
            throw new BusinessException(AccountErrorCode.WITHDRAWAL_REQUESTED);
        }
    }

    // 계약의 공통 검사: 존재 → 역할 일치 → 필수정보 → 이용 가능 상태 순서
    private Member loadUsableMember(LoginUser loginUser) {
        Member member = memberRepository.findById(loginUser.id())
            .orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHENTICATED));
        if (member.getRole() != loginUser.role()) {
            throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
        }
        if (member.getStatus() == MemberStatus.PROFILE_REQUIRED) {
            throw new BusinessException(AccountErrorCode.PROFILE_REQUIRED);
        }
        if (!member.getStatus().canUseService()) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN);
        }
        return member;
    }

    @Override
    public List<Long> findActiveAdminIds() {
        return memberRepository.findIdsByRoleAndStatus(Role.ADMIN, MemberStatus.ACTIVE);
    }

    @Override
    public Map<Long, String> findAdminNames(Collection<Long> adminIds) {
        Map<Long, String> names = new HashMap<>();

        for (Member member : memberRepository.findAllById(adminIds)) {
            if (member.getRole() == Role.ADMIN) {
                names.put(member.getId(), member.getName());
            }
        }

        return names;
    }

    // 워크스페이스에 등록된 소유자 ID를 반환한다. 소유자의 활성 상태는 확인하지 않는다.
    @Override
    public Long requireWorkspaceOwnerId(Long workspaceId) {
        return workspaceRepository.findById(workspaceId)
            .map(Workspace::getMemberId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
    }

    /**
     * 권한 확인을 마친 작업의 워크스페이스 ID별로 소유 고객의 이름을 조회한다.
     * 이름이 없거나 조회되지 않은 워크스페이스는 결과에서 생략한다.
     */
    @Override
    public Map<Long, String> findWorkspaceOwnerNames(Collection<Long> workspaceIds) {
        if (workspaceIds.isEmpty()) {
            return Map.of();
        }

        // 목록에 포함된 워크스페이스를 한 번에 조회하고 소유자 ID를 모은다.
        List<Workspace> workspaces = workspaceRepository.findAllById(workspaceIds);
        List<Long> ownerIds = workspaces.stream()
            .map(Workspace::getMemberId)
            .distinct()
            .toList();

        // 소유자도 일괄 조회해 워크스페이스마다 회원 조회가 반복되는 것을 피한다.
        Map<Long, String> namesByOwnerId = new HashMap<>();
        for (Member member : memberRepository.findAllById(ownerIds)) {
            if (member.getName() != null) {
                namesByOwnerId.put(member.getId(), member.getName());
            }
        }

        // 제작 목록이 가진 워크스페이스 ID로 고객명을 꺼낼 수 있게 매핑한다.
        Map<Long, String> namesByWorkspaceId = new HashMap<>();
        for (Workspace workspace : workspaces) {
            String name = namesByOwnerId.get(workspace.getMemberId());
            if (name != null) {
                namesByWorkspaceId.put(workspace.getId(), name);
            }
        }

        return namesByWorkspaceId;
    }

    // 회원 ID별 이름·역할을 한 번의 조회로 돌려준다. 상태는 따지지 않는다(탈퇴·비활성 회원의 글도 표시해야 하므로)
    @Override
    public Map<Long, MemberProfile> findMemberProfiles(Collection<Long> memberIds) {
        if (memberIds.isEmpty()) {
            return Map.of();
        }

        Map<Long, MemberProfile> profiles = new HashMap<>();
        for (Member member : memberRepository.findAllById(memberIds)) {
            // #70: 탈퇴 완료 회원은 이름을 내보내지 않음 (게시판 작성자 등 표시는 호출자가 대체 문구 사용)
            String name = member.getStatus() == MemberStatus.WITHDRAWN ? null : member.getName();
            profiles.put(member.getId(), new MemberProfile(name, member.getRole()));
        }
        return profiles;
    }
}
