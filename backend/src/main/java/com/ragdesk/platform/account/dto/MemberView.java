package com.ragdesk.platform.account.dto;

import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.entity.MemberStatus;
import com.ragdesk.platform.global.auth.Role;

// GET /me, PUT /me/profile 응답 (#26: id, role, status, email, name, phone, workspaceId)
// ID는 JSON 문자열 (API 2장: BIGINT 정밀도 보존). 워크스페이스가 없으면 workspaceId = null
public record MemberView(String id, Role role, MemberStatus status, String email, String name, String phone,
                         String workspaceId) {

    public static MemberView of(Member member, Long workspaceId) {
        return new MemberView(
            String.valueOf(member.getId()),
            member.getRole(),
            member.getStatus(),
            member.getEmail(),
            member.getName(),
            member.getPhone(),
            workspaceId == null ? null : String.valueOf(workspaceId));
    }

}
