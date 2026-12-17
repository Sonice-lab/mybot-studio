package com.ragdesk.platform.board.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

// API-10-04 요청. 분류는 바꾸지 않는다. 길이 제한은 작성과 같다 (AC-75)
// commentsEnabled는 생략하면 400: 값을 빠뜨린 요청이 댓글 허용 설정을 덮어쓰지 않게 한다
public record BoardPostUpdateRequest(
    @NotBlank @Size(max = 100) String title,
    @NotBlank @Size(max = 5000) String content,
    @NotNull Boolean commentsEnabled) {
}
