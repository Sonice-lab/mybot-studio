package com.ragdesk.platform.knowledge.dto;

import com.ragdesk.platform.application.dto.JobView;

// API-05-08 응답: 작업 + 켜진 챗봇 ID + 활성 지식 버전 ID. BIGINT ID는 문자열
public record ApprovalView(JobView job, String botId, String activeVersionId) {}
