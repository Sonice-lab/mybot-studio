package com.ragdesk.platform.payment.refund.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// 환불 신청 요청 (#31, API-07-01). 사유 필수, 1,000자 이하. 유형·금액은 서버가 정함
public record RefundApplyRequest(@NotBlank @Size(max = 1000) String reason) {
}
