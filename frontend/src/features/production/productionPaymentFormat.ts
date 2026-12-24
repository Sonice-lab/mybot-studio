// C06 견적·결제 화면의 순수 함수와 안내 문구
import { ApiError } from '../../shared/api/ApiError';
import type { OrderView } from './productionPaymentApi';

export type CustomerPaymentAction =
  | 'AGREE_QUOTE'
  | 'CREATE_PAYMENT_ORDER'
  | 'CONTINUE_PAYMENT'
  | 'CHECK_PAYMENT_RESULT';

export interface PageNotice {
  kind: 'status' | 'alert';
  text: string;
}

export const AGREED_MESSAGE =
  '견적에 동의했습니다. 아래에서 결제를 진행해 주세요.';
export const CHECKING_MESSAGE =
  '결제 결과를 확인 중입니다. 서버에서 결제가 확정되기 전에는 완료 처리되지 않으며, 확인이 끝날 때까지 새 결제를 시작할 수 없습니다.';
export const UNCONFIRMED_MESSAGE =
  '아직 결제가 확정되지 않았습니다. 잠시 후 다시 확인해 주세요.';
export const PG_CANCELED_MESSAGE =
  '결제가 완료되지 않았습니다. 주문 만료 전까지 다시 결제할 수 있습니다.';
export const PG_FAILED_MESSAGE =
  '결제창을 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.';
export const PG_NO_TOKEN_MESSAGE =
  '결제 정보를 받지 못했습니다. 잠시 후 다시 시도해 주세요.';
export const STATE_CHANGED_MESSAGE =
  '현재 작업 또는 결제 상태가 바뀌어 처리할 수 없습니다. 최신 상태를 불러왔습니다.';

// 서버가 준 allowedActions에 해당 동작이 있는지 (모르는 코드는 무시)
export function hasCustomerPaymentAction(
  actions: readonly string[],
  code: CustomerPaymentAction,
): boolean {
  return actions.includes(code);
}

// 1차 모의 결제 토큰 (C10과 같은 방식). 결제 수단 입력은 받지 않음
export function mockPaymentToken(order: OrderView): string {
  return `mock-${order.pgPaymentId}`;
}

export interface PaymentActionError {
  message: string;
  refreshJob: boolean; // API-03-03 다시 조회
  refreshQuotes: boolean; // API-03-13도 다시 조회
}

const GENERIC_MESSAGE = '요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.';

// 실행 API 오류를 안내 문구와 후속 조회로 바꿈
// orderStarted: 주문 생성·승인 단계라 네트워크 오류여도 서버에는 이미 반영됐을 수 있음
export function toPaymentActionError(
  error: unknown,
  orderStarted: boolean,
): PaymentActionError {
  const keep = (message: string): PaymentActionError => ({
    message,
    refreshJob: false,
    refreshQuotes: false,
  });
  const job = (message: string): PaymentActionError => ({
    message,
    refreshJob: true,
    refreshQuotes: false,
  });
  const jobAndQuotes = (message: string): PaymentActionError => ({
    message,
    refreshJob: true,
    refreshQuotes: true,
  });

  if (!(error instanceof ApiError)) {
    return orderStarted ? job(GENERIC_MESSAGE) : keep(GENERIC_MESSAGE);
  }

  switch (error.code) {
    case 'VALIDATION_FAILED':
      return keep(
        '요청 정보를 확인하지 못했습니다. 페이지를 새로고침한 뒤 다시 시도해 주세요.',
      );
    case 'FORBIDDEN':
      return keep('이 작업을 처리할 권한이 없습니다.');
    case 'RESOURCE_NOT_FOUND':
      return job('작업 또는 결제 정보를 찾을 수 없습니다.');
    case 'QUOTE_EXPIRED':
      return jobAndQuotes(
        '견적 유효기간(7일)이 만료되었습니다. 상담방에서 운영자에게 새 견적을 요청해 주세요.',
      );
    case 'QUOTE_INVALIDATED':
      return jobAndQuotes(
        '이전 견적은 더 이상 유효하지 않습니다. 최신 견적 상태를 불러왔습니다.',
      );
    case 'PAYMENT_PENDING':
      return job(
        '진행 중이거나 확인 중인 결제가 있습니다. 최신 상태를 불러왔습니다.',
      );
    case 'ORDER_EXPIRED':
      return job(
        '결제 주문의 유효시간(30분)이 만료되었습니다. 최신 상태를 불러왔습니다.',
      );
    case 'PAYMENT_APPROVAL_FAILED':
      return job('결제가 승인되지 않았습니다. 다시 시도해 주세요.');
    case 'PAYMENT_CONFIRMATION_REJECTED':
      return job(
        '결제 정보를 확인할 수 없습니다. 잠시 후 다시 확인하거나 상담방에 문의해 주세요.',
      );
    case 'INVALID_STATE':
      return jobAndQuotes(STATE_CHANGED_MESSAGE);
    case 'PAYMENT_GATEWAY_UNAVAILABLE':
      return job(
        '현재 결제 연동을 사용할 수 없습니다. 잠시 후 다시 시도해 주세요.',
      );
    default:
      if (error.status === 0 || error.status >= 500) {
        return orderStarted ? job(GENERIC_MESSAGE) : keep(GENERIC_MESSAGE);
      }
      return keep(error.message);
  }
}
