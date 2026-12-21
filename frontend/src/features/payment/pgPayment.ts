// 포트원 V2 결제창 호출을 한 곳에 모은 함수 (C06 견적 결제·C10 토큰 결제 공용)
// 결과는 세 가지로만 돌려줌: 결제 인증 완료(paid) / 사용자가 창을 닫음(canceled) / 실패(failed)
// failed의 code·message는 화면에 그대로 보이지 않고 로그·분기용으로만 씀
import {
  Currency,
  PaymentPayMethod,
  requestPayment,
} from '@portone/browser-sdk/v2';
import type { PgCheckout } from '../production/productionPaymentApi';

export interface PgPaymentParams {
  pgCheckout: PgCheckout;
  paymentId: string; // 주문의 pgPaymentId
  orderName: string;
  amount: number; // 주문의 amount (원)
}

export type PgPaymentResult =
  | { kind: 'paid'; paymentToken: string }
  | { kind: 'canceled' }
  | { kind: 'failed'; code: string; message: string };

const CANCELED_CODE = 'PAY_PROCESS_CANCELED';

// 성공인데 토큰이 비어 있는 경우의 code (화면은 이 값으로 문구를 고름)
export const EMPTY_TOKEN_CODE = 'EMPTY_PAYMENT_TOKEN';

export async function requestPgPayment({
  pgCheckout,
  paymentId,
  orderName,
  amount,
}: PgPaymentParams): Promise<PgPaymentResult> {
  try {
    const response = await requestPayment({
      storeId: pgCheckout.storeId,
      channelKey: pgCheckout.channelKey,
      paymentId,
      orderName,
      totalAmount: amount,
      currency: Currency.KRW,
      payMethod: PaymentPayMethod.CARD,
    });

    // 응답이 없으면 결제창이 페이지 이동 방식으로 열린 경우라 결과를 받을 수 없음
    if (!response) {
      return {
        kind: 'failed',
        code: 'NO_RESPONSE',
        message: '결제창 응답이 없습니다.',
      };
    }
    if (response.code !== undefined) {
      // 결제창을 닫으면 code는 FAILURE_TYPE_PG, 취소 여부는 pgCode로 옴
      if (
        response.pgCode === CANCELED_CODE ||
        response.code === CANCELED_CODE
      ) {
        return { kind: 'canceled' };
      }
      return {
        kind: 'failed',
        code: response.code,
        message: response.message ?? '',
      };
    }
    if (!response.paymentToken) {
      return {
        kind: 'failed',
        code: EMPTY_TOKEN_CODE,
        message: '결제 토큰이 비어 있습니다.',
      };
    }
    return { kind: 'paid', paymentToken: response.paymentToken };
  } catch (error) {
    return {
      kind: 'failed',
      code: 'SDK_ERROR',
      message: error instanceof Error ? error.message : '',
    };
  }
}
