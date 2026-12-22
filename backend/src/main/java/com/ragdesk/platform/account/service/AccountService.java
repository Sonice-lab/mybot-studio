package com.ragdesk.platform.account.service;

import com.ragdesk.platform.global.auth.LoginUser;

import java.util.Collection;
import java.util.List;
import java.util.Map;

// account 모듈이 다른 모듈에 제공하는 계약 (docs/detailed-design.md 2장)
// 다른 모듈은 members·workspaces 테이블이나 account 엔티티를 직접 쓰지 않고 이 계약만 부릅니다
// 실패하면 BusinessException을 던지므로, 부르는 쪽은 반환값을 검사할 필요가 없습니다
// 테스트에서는 각자 src/test에 가짜 구현을 두고 씁니다 (팀 규칙: 다른 사람 서비스의 가짜는 src/test에만)
public interface AccountService {

    // 로그인한 회원이 서비스를 이용할 수 있는 상태인지 확인
    // - 회원이 없음                → CommonErrorCode.UNAUTHENTICATED (401)
    // - 비활성·탈퇴 완료            → CommonErrorCode.FORBIDDEN (403)
    // - 고객이 필수정보 미입력       → AccountErrorCode.PROFILE_REQUIRED (403)
    void requireActiveMember(LoginUser loginUser);

    // 고객의 워크스페이스 ID를 돌려줌. requireActiveMember 검사를 포함함
    // 워크스페이스는 로그인 사용자로부터 서버가 찾으므로 다른 고객의 워크스페이스에는 접근할 수 없음
    // - 운영자                     → CommonErrorCode.FORBIDDEN (403)
    // - 필수정보 미입력(워크스페이스 없음) → AccountErrorCode.PROFILE_REQUIRED (403)
    Long requireWorkspace(LoginUser loginUser);

    // 로그인한 사용자가 활성 운영자인지 확인. requireActiveMember 검사를 포함함
    // - 고객                       → CommonErrorCode.FORBIDDEN (403)
    void requireActiveAdmin(LoginUser loginUser);

    // 워크스페이스 행을 잠금 (SELECT ... FOR UPDATE). 같은 워크스페이스의 동시 요청을 한 줄로 세움
    // 예) #33 최초 제작 신청 중복 방지: requireWorkspace로 ID를 받은 뒤 같은 트랜잭션에서 잠금
    // - 반드시 부르는 쪽의 @Transactional 안에서 호출 (트랜잭션 밖이면 잠금이 바로 풀림)
    // - 소유권은 확인하지 않음. workspaceId는 requireWorkspace가 돌려준 값만 넘길 것
    // - 워크스페이스 없음           → CommonErrorCode.RESOURCE_NOT_FOUND (404)
    void lockWorkspace(Long workspaceId);

    // 탈퇴 신청 후 신규 제작·교체·충전 차단 (#70, BR-ACC-02)
    // - 회원 행을 공유 잠금으로 읽음 → 탈퇴 신청과 동시에 와도 새 업무가 끼어들지 않음
    // - 호출자 트랜잭션 안에서, 챗봇 등 다른 행을 잠그기 전에 호출
    //   (공통 잠금 순서: workspace → member → bot …. 워크스페이스를 잠그는 흐름이면 그 다음에)
    // - 회원 없음 → UNAUTHENTICATED (401)
    // - 탈퇴 신청·완료 → WITHDRAWAL_REQUESTED (409)
    // - 트랜잭션 없이 부르면 IllegalTransactionStateException
    void requireNewWorkAllowed(LoginUser loginUser);

    // 활성 운영자(role=ADMIN, status=ACTIVE) ID 목록, ID 오름차순. 없으면 빈 목록 (null 아님)
    // 운영자 전원 알림용 (#24 recordOnceForActiveAdmins, #92). 읽기만 하며 잠그지 않음
    List<Long> findActiveAdminIds();

    // 요청된 운영자 ID를 표시 이름에 매핑한다. 비활성 운영자도 포함한다.
    // 존재하지 않는 회원과 고객은 제외하며, 등록된 이름이 없으면 값은 null이다.
    Map<Long, String> findAdminNames(Collection<Long> adminIds);

    // 워크스페이스 소유 고객의 회원 ID를 반환한다. 업무 알림 수신자 조회에 사용한다.
    // 호출자는 권한 확인을 마친 업무에서 확인한 workspaceId를 전달한다.
    // - 워크스페이스 없음 → CommonErrorCode.RESOURCE_NOT_FOUND (404)
    Long requireWorkspaceOwnerId(Long workspaceId);

    // 권한 확인을 마친 작업의 워크스페이스 ID로 소유 고객의 이름을 조회한다.
    // 이름이 없는 고객과 조회되지 않은 워크스페이스는 결과에서 생략한다.
    Map<Long, String> findWorkspaceOwnerNames(Collection<Long> workspaceIds);

    // 회원 ID로 표시용 정보(이름·역할)를 한 번에 조회한다. 고객·운영자 모두 포함하며 비활성 회원도 포함한다.
    // 존재하지 않는 회원은 결과에서 생략하고, 이름이 없으면 MemberProfile.name은 null이다. 읽기만 하며 잠그지 않는다.
    // 권한 확인은 하지 않으므로 호출자가 권한 확인을 마친 업무에서만 쓴다. (예: 게시판 댓글 작성자 표시, #226)
    // 탈퇴 완료(WITHDRAWN) 회원은 name이 null이다 (#70).
    Map<Long, MemberProfile> findMemberProfiles(Collection<Long> memberIds);
}
