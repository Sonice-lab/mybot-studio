// C05 자료 제출·재제출 API (API-03-03 작업 상세, API-03-05 제출)
import { apiClient } from '../../shared/api/apiClient';

export interface SubmissionQuestion {
  id: string;
  text: string;
  kind: 'CUSTOMER' | 'OUTSIDE';
  expectedPages: number[] | null;
  enabled: boolean;
}

export interface SubmissionView {
  id: string;
  jobId: string;
  version: number;
  fileName: string;
  sizeBytes: number;
  pageCount: number;
  siteName: string;
  contactText: string | null;
  contactUrl: string | null;
  testQuestions: SubmissionQuestion[];
  createdAt: string;
}

export interface SubmissionResult extends SubmissionView {
  roomId: string;
}

export interface SubmissionJob {
  id: string;
  roomId: string;
  status: string;
  displayStatus: string;
  allowedActions: string[];
  latestSubmission: SubmissionView | null;
}

export interface SubmissionMetadata {
  siteName: string;
  contactText: string | null;
  contactUrl: string | null;
  testQuestions: string[];
}

export const submissionApi = {
  getJob: (jobId: string) =>
    apiClient.get<SubmissionJob>(`/production-jobs/${jobId}`),

  // file 1개 + metadata(JSON 파트) multipart
  submit: (jobId: string, file: File, metadata: SubmissionMetadata) => {
    const body = new FormData();
    body.append('file', file);
    body.append(
      'metadata',
      new Blob([JSON.stringify(metadata)], { type: 'application/json' }),
    );
    return apiClient.post<SubmissionResult>(
      `/production-jobs/${jobId}/submissions`,
      body,
    );
  },
};
