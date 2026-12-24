// 생성·테스트 상태를 화면 문구로 바꿈 (화면 설계 O07·10장)
import type { GenerationRun, JobDetail, TestRun } from './types';

// 합격 기준 (화면 설계 O07): 고객 질문 80% 이상 · 범위 밖 2/2 · 추출 실패 10% 이하
export const SEARCH_PASS_MIN = 0.8;
export const EXTRACTION_FAIL_MAX = 0.1;

export function percent(value: number | null): string {
  if (value === null) return '-';
  return `${(value * 100).toFixed(1).replace(/\.0$/, '')}%`;
}

const RUN_STATUS_LABELS: Record<string, string> = {
  QUEUED: '대기 중',
  RUNNING: '실행 중',
  SUCCEEDED: '성공',
  FAILED: '실패',
};

export function runStatusLabel(status: string): string {
  return RUN_STATUS_LABELS[status] ?? status; // 모르는 값은 서버 값 그대로
}

export function runStatusTone(status: string): 'on' | 'off' | 'warn' {
  if (status === 'SUCCEEDED') return 'on';
  if (status === 'FAILED') return 'warn';
  return 'off';
}

const GENERATION_ERRORS: Record<string, string> = {
  INTERRUPTED_BY_RESTART: '서버가 다시 시작되어 중단되었습니다.',
};

export function generationErrorLabel(code: string | null): string {
  if (!code) return '-';
  return GENERATION_ERRORS[code] ?? code;
}

export function isRunning(status: string): boolean {
  return status === 'QUEUED' || status === 'RUNNING';
}

// 화면이 스스로 다시 불러와야 하는 때: 생성·테스트가 도는 중
export function isInProgress(
  job: JobDetail,
  generationRuns: GenerationRun[],
  testRuns: TestRun[],
): boolean {
  return (
    job.status === 'GENERATING' ||
    job.status === 'TESTING' ||
    generationRuns.some((run) => isRunning(run.status)) ||
    testRuns.some((run) => isRunning(run.status))
  );
}

// 버튼이 눌리는 작업 상태 (백엔드 retryGeneration·markRetesting 조건과 같음)
export function canRetryGeneration(job: JobDetail): boolean {
  return job.status === 'GENERATION_FAILED' || job.status === 'TEST_FAILED';
}

export function canRetest(job: JobDetail): boolean {
  return job.status === 'TEST_FAILED' || job.status === 'INSPECTION';
}

export function pagesText(pages: number[] | null): string {
  return pages && pages.length > 0 ? pages.map((page) => `${page} 페이지`).join(', ') : '-';
}

// O07 위쪽의 작업 상태. 서버 표시 문구(displayStatus)는 고객 기준이라 자동 테스트 미통과도 "검수 중"이라
// 운영자 화면에서는 단계를 구분해 보여 줌 (모르는 상태는 서버 문구 그대로)
export function jobStatusTag(job: JobDetail): {
  label: string;
  tone: 'on' | 'off' | 'warn';
} {
  switch (job.status) {
    case 'GENERATING':
      return { label: '자료 생성 중', tone: 'off' };
    case 'TESTING':
      return { label: '자동 테스트 중', tone: 'off' };
    case 'GENERATION_FAILED':
      return { label: '생성 실패', tone: 'warn' };
    case 'TEST_FAILED':
      return { label: '자동 테스트 미통과', tone: 'warn' };
    case 'INSPECTION':
      return { label: '자동 테스트 통과 · 검수 중', tone: 'on' };
    case 'COMPLETED':
      return { label: '제작 완료', tone: 'on' };
    default:
      return { label: job.displayStatus, tone: 'off' };
  }
}

// 검수 답변이 "답변 못 함"일 때의 사유 (RagAnswerService 판정 코드). 모르는 코드는 그대로 보여 줌
const INSPECTION_REASONS: Record<string, string> = {
  INSUFFICIENT_EVIDENCE: '자료에서 충분한 근거를 찾지 못했습니다.',
  SEARCH_ERROR: '검색 중 오류가 났습니다.',
  LLM_ERROR: 'AI 답변을 만들지 못했습니다.',
  // 아래 4개는 CitationValidator가 믿을 수 없는 답을 걸러 낸 사유
  INVALID_OUTPUT: 'AI 답변 형식이 올바르지 않아 보내지 않았습니다.',
  EMPTY_ANSWER: 'AI가 자료에서 답을 찾지 못해 답변이 비었습니다.',
  NO_CITATION: 'AI 답변에 근거 출처가 없어 보내지 않았습니다.',
  INVALID_CITATION: 'AI 답변이 제공되지 않은 근거를 인용해 보내지 않았습니다.',
};

export function inspectionReasonLabel(reason: string | null): string {
  if (!reason) return '-';
  return INSPECTION_REASONS[reason] ?? reason;
}

export const INSPECTION_QUESTION_MAX = 500;

// 테스트 질문 수정 규칙 (화면 설계 O05, 백엔드 TestQuestionServiceImpl.checkRules와 같음)
export const CUSTOMER_QUESTIONS_MIN = 5;
export const OUTSIDE_QUESTIONS_EXACT = 2;
export const TEST_QUESTION_MAX = 500; // 서버 제한은 없고 방문자 질문 길이에 맞춘 화면 제한

// 질문을 고칠 수 있는 작업 상태 (백엔드 findForQuestionEdit)
export function canEditQuestions(job: JobDetail): boolean {
  return ['REVIEWING', 'PAID_REVISION_REVIEW', 'INSPECTION'].includes(
    job.status,
  );
}
