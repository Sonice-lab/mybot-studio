package com.ragdesk.platform.global.response;

import java.util.List;

// 번호 페이지 목록 응답 형식 (api.md 2장): {"items": [...], "page": 1, "size": 10, "totalElements": 25, "totalPages": 3}
// page는 1부터. 글이 하나도 없으면 totalPages는 0
public record PageResult<T>(List<T> items, int page, int size, long totalElements, int totalPages) {
}
