package com.ragdesk.platform.board.dto;

import com.ragdesk.platform.global.auth.Role;

import java.time.Instant;

// API-10-06·07 댓글 (API 명세 부록 C.1 BoardCommentView). BIGINT ID는 문자열 (conventions 6장)
// authorName: 고객은 가린 이름(홍길동 → 홍*동), 운영자·이름이 없는 회원은 null (화면이 역할 라벨로 표시). mine: 요청자 본인 댓글인지 (화면의 삭제 버튼 표시용, 권한은 서버가 따로 검증)
// content는 일반 텍스트 그대로 돌려준다 (HTML을 해석하지 않음)
public record BoardCommentView(String id, String postId, String authorName, Role authorRole, boolean mine,
                               String content, Instant createdAt) {
}
