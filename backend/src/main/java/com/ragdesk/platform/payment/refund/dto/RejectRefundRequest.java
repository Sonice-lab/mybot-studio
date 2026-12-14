package com.ragdesk.platform.payment.refund.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// API-07-06 요청. 사유는 고객 알림 문구에 담김 (DB에 반려 사유 컬럼 없음)
public record RejectRefundRequest(@NotBlank @Size(max = 1000) String reason) {}
