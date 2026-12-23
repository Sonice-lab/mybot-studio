// C11 결제 내역에서 서버 값을 화면 문구로 바꿈. 모르는 값은 서버 값 그대로 표시
import { ApiError } from '../../shared/api/ApiError';

const KIND_LABELS: Record<string, string> = {
  PRODUCTION: '챗봇 제작',
  TOKEN: '토큰 충전',
};

// 백엔드 PaymentRefundSupport.applyRefund 값 (PARTIALLY_REFUNDED)
const STATUS_LABELS: Record<string, string> = {
  PAID: '결제 완료',
  PARTIALLY_REFUNDED: '일부 환불',
  REFUNDED: '환불 완료',
};

export const paymentKindLabel = (kind: string) => KIND_LABELS[kind] ?? kind;
export const paymentStatusLabel = (status: string) =>
  STATUS_LABELS[status] ?? status;

// 목록에 보이는 짧은 불가 사유 (서버 RefundEligibilityService.IneligibleReason)
export function refundIneligibleSummary(reason: string | null): string {
  switch (reason) {
    case 'PRODUCTION_NOT_COMPLETED':
      return '제작 완료 전';
    case 'TOKENS_USED':
      return '토큰 사용·예약됨';
    case 'REFUND_REQUEST_BLOCKS_APPLICATION':
      return '환불 진행 중·종료';
    case 'NO_REFUNDABLE_BALANCE':
      return '환불 완료';
    case 'PAYMENT_ALREADY_REFUNDED':
      return '환불 이력 있음';
    case 'NOT_INITIAL_PRODUCTION':
      return '최초 제작비 아님';
    case 'PAYMENT_NOT_PAID':
      return '결제 미완료';
    default:
      return '환불 불가';
  }
}

// 상세 펼침 안내 문구 (C12 RefundApplyForm의 문구와 같음)
export function refundIneligibleMessage(reason: string | null): string {
  switch (reason) {
    case 'PRODUCTION_NOT_COMPLETED':
      return '제작이 끝나지 않은 결제는 신청할 수 없습니다. 상담방에서 문의해 주세요.';
    case 'TOKENS_USED':
      return '이미 사용했거나 사용 중인 토큰이 있어 환불할 수 없습니다. 한 개도 쓰지 않은 충전 건만 환불할 수 있습니다.';
    case 'REFUND_REQUEST_BLOCKS_APPLICATION':
      return '이 결제는 환불이 진행 중이거나 끝났습니다.';
    case 'NO_REFUNDABLE_BALANCE':
    case 'PAYMENT_ALREADY_REFUNDED':
      return '이미 환불된 결제입니다.';
    case 'NOT_INITIAL_PRODUCTION':
      return '최초 제작비만 신청할 수 있습니다.';
    case 'PAYMENT_NOT_PAID':
      return '결제가 완료되지 않았습니다.';
    default:
      return '이 결제는 환불 신청 대상이 아닙니다.';
  }
}

export function formatAmount(amount: number, currency: string): string {
  const value = amount.toLocaleString('ko-KR');
  return currency === 'KRW' ? `${value}원` : `${value} ${currency}`;
}

const DATE_TIME = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul',
  dateStyle: 'short',
  timeStyle: 'medium',
});

// 서버는 UTC → 한국 시간으로 표시. 값이 없으면 "-"
export function formatDateTime(iso: string | null | undefined): string {
  return iso ? DATE_TIME.format(new Date(iso)) : '-';
}

// 발급 챗봇 이름 맵(botId → 이름)에 없으면 "챗봇 #번호"
export function botLabel(
  botId: string,
  botNames: Readonly<Record<string, string>>,
): string {
  return botNames[botId] ?? `챗봇 #${botId}`;
}

export interface PaymentListError {
  message: string;
  retryable: boolean; // 403은 다시 시도해도 같으므로 false
}

// 첫 조회·더 보기 실패를 화면 문구로 (명세서 6.2)
export function toPaymentListError(error: unknown): PaymentListError {
  const retryable = { retryable: true };
  if (error instanceof ApiError) {
    if (error.status === 403) {
      return {
        message: '결제 내역을 조회할 권한이 없습니다.',
        retryable: false,
      };
    }
    if (error.status === 400) {
      return {
        message:
          '결제 목록 조회 조건이 올바르지 않습니다. 목록을 처음부터 다시 불러와 주세요.',
        ...retryable,
      };
    }
    if (error.status === 0) {
      return {
        message: '서버에 연결할 수 없습니다. 잠시 후 다시 시도해 주세요.',
        ...retryable,
      };
    }
  }
  return {
    message: '결제 내역을 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.',
    ...retryable,
  };
}
