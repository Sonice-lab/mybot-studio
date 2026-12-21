// O06 견적 등록 API (API-03-12)와 입력 검사·오류 문구
import { ApiError } from '../../shared/api/ApiError';
import { apiClient } from '../../shared/api/apiClient';
import type { QuoteView } from './jobDetailApi';

export const AMOUNT_MAX = 100_000_000;
export const REASON_MAX = 1000;

// currency는 보내지 않음 (서버가 KRW로 고정)
export interface QuoteOfferPayload {
  submissionId: string;
  amount: number;
  reason: string;
}

export function registerQuote(
  jobId: string,
  payload: QuoteOfferPayload,
): Promise<QuoteView> {
  return apiClient.post<QuoteView>(
    `/production-jobs/${encodeURIComponent(jobId)}/quotes`,
    payload,
  );
}

// 쉼표·공백 정리. 숫자만 남기지 않고 정리만 해서, 소수·음수·문자는 검사에서 걸림
export function cleanAmountInput(raw: string): string {
  return raw.replace(/[,\s]/g, '');
}

export type AmountCheck =
  | { ok: true; value: number }
  | { ok: false; message: string };

const MSG_AMOUNT_EMPTY = '견적 금액을 입력해 주세요.';
const MSG_AMOUNT_INVALID = '견적 금액은 1원 이상의 정수로 입력해 주세요.';
const MSG_AMOUNT_MAX = `견적 금액은 ${AMOUNT_MAX.toLocaleString('ko-KR')}원 이하로 입력해 주세요.`;

export function checkAmount(raw: string): AmountCheck {
  const cleaned = cleanAmountInput(raw);
  if (cleaned === '') return { ok: false, message: MSG_AMOUNT_EMPTY };
  if (!/^[0-9]+$/.test(cleaned)) return { ok: false, message: MSG_AMOUNT_INVALID };
  const value = Number(cleaned);
  if (!Number.isSafeInteger(value) || value < 1) {
    return {
      ok: false,
      message: Number.isSafeInteger(value) ? MSG_AMOUNT_INVALID : MSG_AMOUNT_MAX,
    };
  }
  if (value > AMOUNT_MAX) return { ok: false, message: MSG_AMOUNT_MAX };
  return { ok: true, value };
}

export const MSG_REASON_EMPTY = '산정 사유를 입력해 주세요.';

export interface RegisterFailure {
  message: string;
  amountError: string | null;
  reasonError: string | null;
  refetch: boolean;
  notFound: boolean;
}

const MSG_VALIDATION =
  '입력한 견적 금액(1원 이상 정수) 또는 산정 사유를 다시 확인해 주세요.';
const MSG_FORBIDDEN = '견적을 등록할 권한이 없습니다.';
const MSG_NOT_FOUND = '제작 작업을 찾을 수 없습니다.';
const MSG_ASSIGNED =
  '다른 운영자가 담당 중인 작업입니다. 최신 상태를 다시 불러왔습니다.';
const MSG_PAYMENT_PENDING =
  '진행 중이거나 확인 중인 결제가 있어 견적을 등록할 수 없습니다. 최신 상태를 다시 불러왔습니다.';
const MSG_INVALID_STATE =
  '현재 작업 상태 또는 테스트 질문·제출본 조건이 바뀌어 견적을 등록할 수 없습니다. 최신 상태를 다시 불러왔습니다.';
const MSG_FAILED = '견적을 등록하지 못했습니다. 잠시 후 다시 시도해 주세요.';

export function toRegisterFailure(error: unknown): RegisterFailure {
  const base: RegisterFailure = {
    message: MSG_FAILED,
    amountError: null,
    reasonError: null,
    refetch: false,
    notFound: false,
  };
  if (!(error instanceof ApiError)) return base;

  if (error.status === 400) {
    const amountError =
      error.fieldErrors.find((item) => item.field === 'amount')?.message ?? null;
    const reasonError =
      error.fieldErrors.find((item) => item.field === 'reason')?.message ?? null;
    const submissionError =
      error.fieldErrors.find((item) => item.field === 'submissionId')?.message ??
      null;
    if (amountError || reasonError || submissionError) {
      return {
        ...base,
        message: submissionError ?? '',
        amountError,
        reasonError,
      };
    }
    return { ...base, message: MSG_VALIDATION };
  }
  if (error.status === 403) return { ...base, message: MSG_FORBIDDEN };
  if (error.status === 404) {
    return { ...base, message: MSG_NOT_FOUND, notFound: true };
  }
  if (error.status === 409) {
    if (error.code === 'ROOM_ASSIGNED_TO_OTHER') {
      return { ...base, message: MSG_ASSIGNED, refetch: true };
    }
    if (error.code === 'PAYMENT_PENDING') {
      return { ...base, message: MSG_PAYMENT_PENDING, refetch: true };
    }
    return { ...base, message: MSG_INVALID_STATE, refetch: true };
  }
  return base;
}
