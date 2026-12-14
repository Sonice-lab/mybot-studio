package com.ragdesk.platform.knowledge.pdf;

import java.util.List;

// PDF 원본 → 페이지별 글 (계약: #35 댓글 2026-12-10, 구현은 #35)
// - 1쪽부터 원본 순서대로 모든 페이지, 개별 페이지 실패는 PageText(pageNo, "", true)
// - 문서 자체를 못 읽으면 PdfExtractionException (시간 초과 시 부분 결과 없음)
public interface PdfTextExtractor {

    List<PageText> extract(String objectKey);
}
