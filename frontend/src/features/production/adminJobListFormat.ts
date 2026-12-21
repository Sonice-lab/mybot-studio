// O02 제작 작업 목록의 필터 값·주소(쿼리) 읽기·오류 문구
import { ApiError } from '../../shared/api/ApiError';

export interface FilterOption {
  value: string;
  label: string;
}

// 서버가 받는 18개 상태. 필터 선택지와 전송용으로만 씀
export const JOB_STATUS_FILTER_OPTIONS: readonly FilterOption[] = [
  { value: 'CONSULTING', label: '상담 중' },
  { value: 'SUBMISSION_REQUIRED', label: '자료 제출 필요' },
  { value: 'REVIEWING', label: '자료 검토 중' },
  { value: 'REVISION_REQUIRED', label: '자료 보완 필요' },
  { value: 'QUOTED', label: '견적 확인·결제 대기' },
  { value: 'QUOTE_EXPIRED', label: '견적 만료' },
  { value: 'PAID', label: '결제 완료 (생성 대기)' },
  { value: 'GENERATING', label: '챗봇 생성 중' },
  { value: 'TESTING', label: '자동 테스트 중' },
  { value: 'GENERATION_FAILED', label: '생성 실패 (제작 지연)' },
  { value: 'TEST_FAILED', label: '테스트 실패' },
  { value: 'INSPECTION', label: '검수 대기' },
  { value: 'PAID_REVISION_REVIEW', label: '결제 후 보완 검토' },
  { value: 'COMPLETED', label: '제작 완료' },
  { value: 'CANCELED', label: '신청 취소' },
  { value: 'IMPOSSIBLE', label: '제작 불가' },
  { value: 'REFUNDING', label: '환불 처리 중' },
  { value: 'REFUNDED', label: '환불 완료' },
];

export const JOB_KIND_FILTER_OPTIONS: readonly FilterOption[] = [
  { value: 'INITIAL', label: '최초 제작' },
  { value: 'REPLACEMENT', label: 'PDF 교체' },
];

export interface QuickStatusFilter {
  key: string;
  label: string;
  statuses: readonly string[];
}

// 대시보드 대기 업무 카드와 같은 묶음
export const QUICK_STATUS_FILTERS: readonly QuickStatusFilter[] = [
  { key: 'all', label: '전체', statuses: [] },
  { key: 'new', label: '신규 신청', statuses: ['CONSULTING'] },
  { key: 'review', label: '자료 검토', statuses: ['REVIEWING'] },
  {
    key: 'failed',
    label: '생성 실패',
    statuses: ['GENERATION_FAILED', 'TEST_FAILED'],
  },
  { key: 'inspection', label: '검수', statuses: ['INSPECTION'] },
];

export const MULTI_STATUS_VALUE = '__multi__';

const STATUS_LABELS = new Map(
  JOB_STATUS_FILTER_OPTIONS.map((option) => [option.value, option.label]),
);
const KIND_VALUES = new Set(JOB_KIND_FILTER_OPTIONS.map((o) => o.value));

export function statusFilterLabel(status: string): string {
  return STATUS_LABELS.get(status) ?? status;
}

export interface JobListFilters {
  statuses: string[];
  kind: string | null;
  hasInvalid: boolean; // 알 수 없는 값이 있어 제외했는지
}

// 주소의 status(반복 가능)·kind에서 알려진 값만 남김
export function parseJobListFilters(
  searchParams: URLSearchParams,
): JobListFilters {
  const statuses: string[] = [];
  let hasInvalid = false;
  for (const value of searchParams.getAll('status')) {
    if (!STATUS_LABELS.has(value)) hasInvalid = true;
    else if (!statuses.includes(value)) statuses.push(value);
  }
  const rawKind = searchParams.get('kind');
  let kind: string | null = null;
  if (rawKind !== null) {
    if (KIND_VALUES.has(rawKind)) kind = rawKind;
    else hasInvalid = true;
  }
  return { statuses, kind, hasInvalid };
}

export function toFilterSearchParams(
  statuses: readonly string[],
  kind: string | null,
): URLSearchParams {
  const params = new URLSearchParams();
  statuses.forEach((status) => params.append('status', status));
  if (kind) params.set('kind', kind);
  return params;
}

// 빠른 필터가 눌린 상태인지 (순서와 상관없이 같은 상태 묶음이면 true)
export function isQuickFilterActive(
  quick: QuickStatusFilter,
  statuses: readonly string[],
): boolean {
  return (
    quick.statuses.length === statuses.length &&
    quick.statuses.every((status) => statuses.includes(status))
  );
}

export function multiStatusLabel(statuses: readonly string[]): string {
  return `복수 선택 (${statuses.map(statusFilterLabel).join(' · ')})`;
}

export function statusBannerText(statuses: readonly string[]): string {
  return `적용된 상태 필터: ${statuses.map(statusFilterLabel).join(', ')}`;
}

export interface JobListError {
  message: string;
  canRetry: boolean;
}

const SERVER_ERROR_MESSAGE =
  '제작 작업 목록을 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.';

// 오류 종류별 한국어 문구. 403은 다시 시도해도 같으므로 재시도 숨김
export function toJobListError(error: unknown): JobListError {
  if (error instanceof ApiError) {
    if (error.status === 400) {
      return {
        message:
          '제작 목록 조회 조건이 올바르지 않습니다. 필터를 초기화한 뒤 다시 시도해 주세요.',
        canRetry: true,
      };
    }
    if (error.status === 403) {
      return {
        message: '제작 작업 목록을 조회할 권한이 없습니다.',
        canRetry: false,
      };
    }
    if (error.status === 0) {
      return {
        message: '서버에 연결할 수 없습니다. 잠시 후 다시 시도해 주세요.',
        canRetry: true,
      };
    }
  }
  return { message: SERVER_ERROR_MESSAGE, canRetry: true };
}

export function isValidationError(error: unknown): boolean {
  return error instanceof ApiError && error.status === 400;
}
