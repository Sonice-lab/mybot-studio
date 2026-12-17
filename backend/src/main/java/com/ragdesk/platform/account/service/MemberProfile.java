package com.ragdesk.platform.account.service;

import com.ragdesk.platform.global.auth.Role;

// 회원 ID로 조회한 표시용 정보 (이름, 역할). 이름이 등록되지 않은 회원은 name이 null
// 예) 게시판 댓글 작성자 표시 (BoardCommentView.authorName·authorRole)
public record MemberProfile(String name, Role role) {
}
