package com.ragdesk.platform.knowledge.pdf;

// 문서 단위 추출 실패 (계약: #35 댓글 2026-12-10). 생성 워커가 reason을 실패 코드로 기록
public class PdfExtractionException extends RuntimeException {

    public enum Reason {
        INVALID_PDF,         // 손상·암호화로 문서를 열 수 없음
        TIMEOUT,             // 추출 제한 시간 초과
        STORAGE_READ_FAILED  // 저장소에서 원본을 열거나 읽지 못함
    }

    private final Reason reason;

    public PdfExtractionException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public PdfExtractionException(Reason reason, String message) {
        this(reason, message, null);
    }

    public Reason reason() {
        return reason;
    }
}
