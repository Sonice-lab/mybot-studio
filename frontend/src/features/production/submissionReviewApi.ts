// O05 제출 자료 검토 API (API-03-06 커서 조회, API-03-07 PDF 단기 열람 URL)
import { ApiError } from '../../shared/api/ApiError';
import { apiClient } from '../../shared/api/apiClient';
import { getDevUser } from '../../shared/api/devAuth';
import { getAccessToken } from '../../shared/api/tokenStore';
import type { CursorPage, SubmissionView } from './jobDetailApi';

export interface SubmissionFileView {
  url: string;
  expiresAt: string;
}

const PAGE_LIMIT = 30;
const REVOKE_DELAY_MS = 60_000;

export const PDF_MSG_FORBIDDEN = 'PDF를 열람할 권한이 없습니다.';
export const PDF_MSG_NOT_FOUND = 'PDF 파일을 찾을 수 없습니다.';
export const PDF_MSG_FAILED =
  'PDF를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.';
export const PDF_MSG_UNAUTHENTICATED =
  '인증이 만료되었습니다. 다시 로그인한 뒤 시도해 주세요.';

export class PdfOpenError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'PdfOpenError';
  }
}

// API-03-06
export function listSubmissions(
  jobId: string,
  cursor?: string,
): Promise<CursorPage<SubmissionView>> {
  const query = new URLSearchParams({ limit: String(PAGE_LIMIT) });
  if (cursor) query.set('cursor', cursor);
  return apiClient.get<CursorPage<SubmissionView>>(
    `/production-jobs/${encodeURIComponent(jobId)}/submissions?${query.toString()}`,
  );
}

// API-03-07: 열 때마다 새로 발급 (유효 5분)
export function issueSubmissionFile(
  submissionId: string,
): Promise<SubmissionFileView> {
  return apiClient.get<SubmissionFileView>(
    `/submissions/${encodeURIComponent(submissionId)}/file`,
  );
}

function messageForStatus(status: number): string {
  if (status === 401) return PDF_MSG_UNAUTHENTICATED;
  if (status === 403) return PDF_MSG_FORBIDDEN;
  if (status === 404) return PDF_MSG_NOT_FOUND;
  return PDF_MSG_FAILED;
}

// 로컬·테스트: /content 는 인증 헤더가 필요해 직접 fetch 로 받음
async function fetchLocalPdfBlob(path: string): Promise<Blob> {
  const headers = new Headers({ Accept: 'application/pdf' });
  const token = getAccessToken();
  if (token) headers.set('Authorization', `Bearer ${token}`);
  const devUser = getDevUser();
  if (devUser) {
    headers.set('X-Dev-User-Id', devUser.id);
    headers.set('X-Dev-Role', devUser.role);
  }

  let response: Response;
  try {
    response = await fetch(path, {
      method: 'GET',
      headers,
      credentials: 'same-origin',
    });
  } catch {
    throw new PdfOpenError(PDF_MSG_FAILED);
  }
  if (!response.ok) throw new PdfOpenError(messageForStatus(response.status));
  return new Blob([await response.arrayBuffer()], { type: 'application/pdf' });
}

// 404면 만료 가능성이 있어 URL을 다시 발급받아 1번만 재시도
async function loadLocalPdf(
  submissionId: string,
  firstPath: string,
): Promise<Blob> {
  try {
    return await fetchLocalPdfBlob(firstPath);
  } catch (error) {
    if (!(error instanceof PdfOpenError) || error.message !== PDF_MSG_NOT_FOUND)
      throw error;
  }
  const reissued = await issueSubmissionFile(submissionId);
  const target = toLocalPath(reissued.url);
  if (target === null) throw new PdfOpenError(PDF_MSG_FAILED);
  return fetchLocalPdfBlob(target);
}

// 같은 출처의 /api/v1/ 경로면 그 경로를, 아니면 null
function toLocalPath(url: string): string | null {
  let parsed: URL;
  try {
    parsed = new URL(url, window.location.origin);
  } catch {
    return null;
  }
  if (
    parsed.origin === window.location.origin &&
    parsed.pathname.startsWith('/api/v1/')
  ) {
    return `${parsed.pathname}${parsed.search}`;
  }
  return null;
}

function clickLink(href: string, fileName?: string, newTab = false): void {
  const anchor = document.createElement('a');
  anchor.href = href;
  if (fileName) anchor.download = fileName;
  if (newTab) {
    anchor.target = '_blank';
    anchor.rel = 'noopener noreferrer';
  }
  document.body.appendChild(anchor);
  anchor.click();
  anchor.remove();
}

function openBlob(blob: Blob, fileName: string): 'opened' | 'downloaded' {
  const objectUrl = URL.createObjectURL(blob);
  setTimeout(() => URL.revokeObjectURL(objectUrl), REVOKE_DELAY_MS);
  // 직접 만든 Blob 주소라 opener 를 끊는 것으로 충분함 (noopener 를 쓰면 차단 여부를 알 수 없음)
  const opened = window.open(objectUrl, '_blank');
  if (opened) {
    opened.opener = null;
    return 'opened';
  }
  clickLink(objectUrl, fileName);
  return 'downloaded';
}

// 새 탭으로 PDF 열기. 팝업이 막히면 다운로드로 대체하고 'downloaded' 를 돌려줌
export async function openSubmissionPdf(
  submissionId: string,
  fileName: string,
): Promise<'opened' | 'downloaded'> {
  let issued: SubmissionFileView;
  try {
    issued = await issueSubmissionFile(submissionId);
  } catch (error) {
    if (error instanceof ApiError) throw new PdfOpenError(messageForStatus(error.status));
    throw new PdfOpenError(PDF_MSG_FAILED);
  }

  const localPath = toLocalPath(issued.url);
  if (localPath !== null) {
    const blob = await loadLocalPdf(submissionId, localPath);
    return openBlob(blob, fileName);
  }

  // 운영: 외부 서명 주소. 인증 헤더는 절대 붙이지 않음
  let external: URL;
  try {
    external = new URL(issued.url);
  } catch {
    throw new PdfOpenError(PDF_MSG_FAILED);
  }
  if (external.protocol !== 'https:') throw new PdfOpenError(PDF_MSG_FAILED);
  // noopener 로 열면 성공해도 null 이 반환되어 차단 여부를 알 수 없으므로 한 번만 엽니다
  window.open(external.href, '_blank', 'noopener,noreferrer');
  return 'opened';
}
