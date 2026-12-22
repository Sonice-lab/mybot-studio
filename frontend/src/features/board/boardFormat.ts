// 공지 화면에서 쓰는 표시용 함수 모음
import { ApiError } from '../../shared/api/ApiError';

// 시각은 UTC로 받아 한국 시간으로 표시 (예: 2026-12-17 15:30)
function seoulParts(iso: string): Record<string, string> | null {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return null;
  const parts: Record<string, string> = {};
  for (const part of new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Asia/Seoul',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).formatToParts(date)) {
    parts[part.type] = part.value;
  }
  return parts;
}

export function formatDateTime(iso: string): string {
  const p = seoulParts(iso);
  if (!p) return iso;
  return `${p.year}-${p.month}-${p.day} ${p.hour}:${p.minute}`;
}

// 날짜만 (예: 2026-12-17)
export function formatDate(iso: string): string {
  const p = seoulParts(iso);
  if (!p) return iso;
  return `${p.year}-${p.month}-${p.day}`;
}

// 댓글 작성자 표시. 이름이 없으면 역할로 대신함
export function authorLabel(name: string | null, role: string): string {
  if (name) return name;
  return role === 'ADMIN' ? '운영자' : '고객';
}

export function isNotFound(error: unknown): boolean {
  return error instanceof ApiError && error.status === 404;
}

// 서버 오류를 사용자 안내 문구로 (401은 apiClient가 처리)
export function boardErrorMessage(error: unknown, fallback: string): string {
  if (!(error instanceof ApiError)) return fallback;
  switch (error.status) {
    case 403:
      return '이 작업을 할 권한이 없습니다.';
    case 404:
      return '삭제되었거나 없는 글입니다.';
    case 429:
      return '요청이 너무 많습니다. 잠시 후 다시 시도해 주세요.';
    default:
      return error.message || fallback;
  }
}

// 주소의 ?page= 값을 페이지 번호로. 숫자가 아니거나 1보다 작으면 1
export function parsePage(value: string | null): number {
  const page = Number(value);
  return Number.isInteger(page) && page >= 1 ? page : 1;
}

export const PAGE_BUTTON_COUNT = 5;

// 번호 버튼은 5개씩 한 묶음: 1~5, 6~10, 11~15 …  현재 페이지가 속한 묶음의 첫 번호
export function blockStart(page: number): number {
  return Math.floor((page - 1) / PAGE_BUTTON_COUNT) * PAGE_BUTTON_COUNT + 1;
}

// 현재 묶음의 번호 버튼 목록 (마지막 묶음은 totalPages까지만)
export function pageNumbers(page: number, totalPages: number): number[] {
  const start = blockStart(page);
  const end = Math.min(start + PAGE_BUTTON_COUNT - 1, totalPages);
  return end < start ? [] : Array.from({ length: end - start + 1 }, (_, index) => start + index);
}
