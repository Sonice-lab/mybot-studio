package com.ragdesk.platform.knowledge.pdf;
// #35 추출 결과 (형식 합의: #35 댓글 2026-12-04). 1쪽부터 모든 페이지,
// 실패 페이지는 failed=true·text=""
public record PageText(int pageNo, String text, boolean failed) {
}
