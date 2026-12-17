package com.ragdesk.platform.board.dto;

import com.ragdesk.platform.board.entity.BoardPostCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// API-10-03 요청. 길이 제한: 제목 100자·본문 5,000자 (AC-75). 빈 값·공백만 있는 값은 거절
// category가 없으면 공지로 본다. P0에서는 공지만 허용하며 다른 분류는 서비스가 400으로 거절한다
// commentsEnabled가 없으면 댓글 허용 (BR-BRD-04)
public record BoardPostCreateRequest(
    BoardPostCategory category,
    @NotBlank @Size(max = 100) String title,
    @NotBlank @Size(max = 5000) String content,
    Boolean commentsEnabled) {
}
