// 생성·자동 테스트·검수 화면(O07)에서 쓰는 서버 응답 모양 (API 명세 14장, 백엔드 knowledge/dto)
// ID는 BIGINT라 문자열로 옴. 비율은 0~1

export type TestQuestionKind = 'CUSTOMER' | 'OUTSIDE' | (string & {});

export interface TestQuestion {
  id: string;
  text: string;
  kind: TestQuestionKind;
  expectedPages: number[] | null;
  enabled: boolean;
}

// GET /production-jobs/{jobId} (운영자용). O07에 필요한 것만
export interface JobDetail {
  id: string;
  kind: string;
  botId: string;
  roomId: string;
  status: string; // ProductionJobStatus. 문구는 displayStatus를 그대로 보여 줌
  displayStatus: string;
  assignedAdminId: string | null;
  allowedActions: string[];
  latestSubmission: {
    id: string;
    version: number;
    fileName: string;
    pageCount: number;
    testQuestions: TestQuestion[];
  } | null;
}

export type GenerationRunStatus =
  'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'FAILED' | (string & {});

// API-05-01
export interface GenerationRun {
  id: string;
  versionId: string;
  status: GenerationRunStatus;
  startedAt: string | null;
  finishedAt: string | null;
  errorCode: string | null;
}

export type TestRunStatus =
  'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'FAILED' | (string & {});

export type TestReasonCode =
  | 'EXPECTED_PAGE_MATCH'
  | 'EXPECTED_PAGE_MISSING'
  | 'INSUFFICIENT_EVIDENCE'
  | 'OUTSIDE_FALLBACK'
  | 'OUTSIDE_NOT_FALLBACK'
  | 'SEARCH_ERROR'
  | 'LLM_ERROR'
  | (string & {});

// API-05-04 질문별 결과
export interface TestResult {
  questionId: string;
  passed: boolean;
  reasonCode: TestReasonCode;
  reason: string; // 운영자에게 그대로 보여 줄 한 줄 설명
  expectedPages: number[] | null;
  matchedPages: number[]; // 기대 페이지 중 찾아온 근거에 든 쪽
}

// API-05-03 목록 항목 · API-05-04 상세 (results는 상세에서만)
// 끝까지 채점하지 못한 실행(대기·실행 중·실패)은 searchPassRate·outOfScopePassed가 null
export interface TestRun {
  id: string;
  versionId: string;
  settingId: string;
  status: TestRunStatus;
  searchPassRate: number | null;
  outOfScopePassed: boolean | null;
  extractionFailureRate: number | null;
  passed: boolean | null;
  createdAt: string;
  results: TestResult[] | null;
}

// API-05-06 재테스트 응답
export interface TestRunStarted {
  runId: string;
  status: TestRunStatus;
}

export interface Page<T> {
  items: T[];
  nextCursor: string | null;
}

export type InspectionOutcome =
  'ANSWERED' | 'FALLBACK' | 'ERROR' | (string & {});

// API-05-07 검수 답변. sources(출처)는 운영자 검수 전용 (방문자 화면에는 없음)
// ANSWERED만 answer·sources가 있고, FALLBACK·ERROR는 reason(판정 사유 코드)만 있음
export interface InspectionSource {
  chunkId: string;
  page: number; // 청크가 시작하는 쪽
  title: string | null; // 청크의 제목 경로
  excerpt: string; // 본문 앞부분
}

export interface InspectionAnswer {
  outcome: InspectionOutcome;
  answer: string | null;
  reason: string | null;
  sources: InspectionSource[];
}

// API-05-08 최초 승인 응답
export interface Approval {
  job: { id: string; status: string; displayStatus: string };
  botId: string;
  activeVersionId: string;
}

// API-03-08 PUT 요청의 질문 한 개. 새 질문은 id 없이, 범위 밖 질문은 expectedPages를 null로
// (삭제는 없음 — 끄기(enabled=false)로 뺌)
export interface TestQuestionInput {
  id?: string;
  text: string;
  kind: TestQuestionKind;
  expectedPages: number[] | null;
  enabled: boolean;
}
