// O02 제작 작업 목록의 필터 값·주소(쿼리) 읽기·오류 문구
import { ApiError } from '../../shared/api/ApiError';

export interface FilterOption {
  value: string;
  label: string;
}

export const QUOTE_STATUS_FILTERS = [
  'QUOTE_CONFIRMATION',
  'PAYMENT_WAITING',
  'QUOTE_EXPIRED',
] as const;

// 작업 상태와 서버 표시 상태를 기준으로 구성하는 화면용 필터.
export const JOB_STATUS_FILTER_OPTIONS: readonly FilterOption[] = [
  { value: 'CONSULTING', label: '상담 중' },
  { value: 'SUBMISSION_REQUIRED', label: '제출 대기' },
  { value: 'REVIEWING', label: '자료 검토' },
  { value: 'REVISION_REQUIRED', label: '자료 보완' },
  { value: 'PAID_REVISION_REVIEW', label: '자료 보완 (결제)' },
  { value: 'QUOTE_CONFIRMATION', label: '견적 확인' },
  { value: 'PAYMENT_WAITING', label: '결제 대기' },
  { value: 'QUOTE_EXPIRED', label: '견적 만료' },
  { value: 'PAID', label: '생성 대기' },
  { value: 'GENERATING', label: '생성 중' },
  { value: 'GENERATION_FAILED', label: '생성 실패' },
  { value: 'TESTING', label: '테스트 중' },
  { value: 'TEST_FAILED', label: '테스트 실패' },
  { value: 'INSPECTION', label: '검수 대기' },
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

// 작업 단계별 탭. 대시보드에서 전달된 복수 상태도 별도로 유지한다.
export const QUICK_STATUS_FILTERS: readonly QuickStatusFilter[] = [
  { key: 'all', label: '전체', statuses: [] },
  { key: 'new', label: '상담', statuses: ['CONSULTING'] },
  {
    key: 'review',
    label: '자료',
    statuses: [
      'SUBMISSION_REQUIRED',
      'REVIEWING',
      'REVISION_REQUIRED',
      'PAID_REVISION_REVIEW',
    ],
  },
  {
    key: 'quote-payment',
    label: '견적·결제',
    statuses: QUOTE_STATUS_FILTERS,
  },
  {
    key: 'generation',
    label: '생성',
    statuses: ['PAID', 'GENERATING', 'GENERATION_FAILED'],
  },
  { key: 'testing', label: '테스트', statuses: ['TESTING', 'TEST_FAILED'] },
  { key: 'inspection', label: '검수', statuses: ['INSPECTION'] },
  {
    key: 'closed',
    label: '종료',
    statuses: ['COMPLETED', 'CANCELED', 'IMPOSSIBLE', 'REFUNDING', 'REFUNDED'],
  },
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
  tab: QuickStatusFilter;
  hasInvalid: boolean; // 알 수 없는 값이 있어 제외했는지
}

// 주소의 status(반복 가능)·kind에서 알려진 값만 남김
export function parseJobListFilters(
  searchParams: URLSearchParams,
): JobListFilters {
  const statuses: string[] = [];
  let hasInvalid = false;
  for (const value of searchParams.getAll('status')) {
    if (value === 'QUOTED') {
      for (const status of QUOTE_STATUS_FILTERS) {
        if (!statuses.includes(status)) statuses.push(status);
      }
      continue;
    }
    if (!STATUS_LABELS.has(value)) hasInvalid = true;
    else if (!statuses.includes(value)) statuses.push(value);
  }
  const rawKind = searchParams.get('kind');
  let kind: string | null = null;
  if (rawKind !== null) {
    if (KIND_VALUES.has(rawKind)) kind = rawKind;
    else hasInvalid = true;
  }
  const requestedTab = QUICK_STATUS_FILTERS.find(
    (tab) => tab.key === searchParams.get('tab'),
  );
  const fitsTab = (tab: QuickStatusFilter) =>
    tab.statuses.length === 0 ||
    statuses.every((status) => tab.statuses.includes(status));
  const inferredTab =
    statuses.length > 0
      ? QUICK_STATUS_FILTERS.find(
          (tab) => tab.statuses.length > 0 && fitsTab(tab),
        )
      : undefined;
  const tab =
    requestedTab && fitsTab(requestedTab)
      ? requestedTab
      : (inferredTab ?? QUICK_STATUS_FILTERS[0]);
  return { statuses, kind, tab, hasInvalid };
}

export function toFilterSearchParams(
  statuses: readonly string[],
  kind: string | null,
  tab?: string,
  mine = false,
): URLSearchParams {
  const params = new URLSearchParams();
  statuses.forEach((status) => params.append('status', status));
  if (kind) params.set('kind', kind);
  if (tab) params.set('tab', tab);
  if (mine) params.set('mine', 'true');
  return params;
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
