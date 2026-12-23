// 생성·자동 테스트·검수 API 호출 모음 (운영자 전용)
import { apiClient } from '../../shared/api/apiClient';
import type {
  Approval,
  GenerationRun,
  InspectionAnswer,
  JobDetail,
  Page,
  TestQuestion,
  TestQuestionInput,
  TestRun,
  TestRunStarted,
} from './types';

function jobPath(jobId: string): string {
  return `/production-jobs/${encodeURIComponent(jobId)}`;
}

export const knowledgeApi = {
  // 작업 상태·제출본의 테스트 질문 (질문 문구를 결과표에 붙이는 데 씀)
  getJob: (jobId: string) => apiClient.get<JobDetail>(jobPath(jobId)),

  // API-05-01 생성 이력 (최신순 첫 페이지)
  listGenerationRuns: (jobId: string) =>
    apiClient.get<Page<GenerationRun>>(`${jobPath(jobId)}/generation-runs`),

  // API-05-02 생성 재시도 (202). 생성 실패·자동 테스트 미통과에서만, 같은 설정으로
  retryGeneration: (jobId: string) =>
    apiClient.post<GenerationRun>(`${jobPath(jobId)}/generation-retry`),

  // API-05-03 테스트 실행 목록 (최신순, results 없음)
  listTestRuns: (jobId: string, cursor?: string) =>
    apiClient.get<Page<TestRun>>(
      `${jobPath(jobId)}/test-runs${cursor ? `?cursor=${encodeURIComponent(cursor)}` : ''}`,
    ),

  // API-05-04 실행 1건 + 질문별 결과
  getTestRun: (runId: string) =>
    apiClient.get<TestRun>(`/test-runs/${encodeURIComponent(runId)}`),

  // API-05-06 재테스트 (202, 채점은 백그라운드). 담당 운영자만
  retest: (jobId: string) =>
    apiClient.post<TestRunStarted>(`${jobPath(jobId)}/test-runs`),

  // API-05-07 검수 질문 (담당 운영자만). 작업이 INSPECTION이고 최신 테스트가 통과일 때만. 고객 토큰 차감 없음
  askInspection: (jobId: string, question: string) =>
    apiClient.post<InspectionAnswer>(`${jobPath(jobId)}/inspection-questions`, {
      question,
    }),

  // API-05-08 최초 승인. "실제 검수 확인"을 체크해야 함. 챗봇이 켜지고 기본 토큰 100개 (처음 한 번만)
  approve: (jobId: string) =>
    apiClient.post<Approval>(`${jobPath(jobId)}/approve`, {
      manualInspectionConfirmed: true,
    }),

  // API-03-08 테스트 질문 수정 (담당 운영자만). 보낸 질문만 바뀌고, 응답은 전체 질문 목록
  // 400: 입력 규칙 위반(고객 5개 이상·기대 페이지 1~쪽수·범위 밖 정확히 2개) / 409: 수정 불가 상태·다른 운영자 담당
  updateTestQuestions: (submissionId: string, questions: TestQuestionInput[]) =>
    apiClient.put<Page<TestQuestion>>(
      `/submissions/${encodeURIComponent(submissionId)}/test-questions`,
      { questions },
    ),
};
