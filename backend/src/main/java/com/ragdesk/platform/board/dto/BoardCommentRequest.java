package com.ragdesk.platform.board.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// API-10-07 요청. 500자 이하, 빈 값·공백만 있는 값은 거절 (AC-75). 작성자는 로그인 정보로만 정한다
public record BoardCommentRequest(@NotBlank @Size(max = 500) String content) {
}
