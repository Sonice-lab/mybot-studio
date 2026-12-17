package com.ragdesk.platform.board.dto;

import com.ragdesk.platform.global.auth.Role;

import java.time.Instant;

// API-10-06·07 댓글 (API 명세 부록 C.1 BoardCommentView). BIGINT ID는 문자열 (conventions 6장)
// authorName: 회원 이름, 등록된 이름이 없으면 null. mine: 요청자 본인 댓글인지 (화면의 삭제 버튼 표시용, 권한은 서버가 따로 검증)
// content는 일반 텍스트 그대로 돌려준다 (HTML을 해석하지 않음)
public record BoardCommentView(String id, String postId, String authorName, Role authorRole, boolean mine,
                               String content, Instant createdAt) {
}
