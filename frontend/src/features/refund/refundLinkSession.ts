import type { RefundView } from './types';

const key = (memberId: string, paymentId: string) =>
  `refund-link:${memberId}:${paymentId}`;

export function rememberRefundLink(memberId: string, refund: RefundView) {
  try {
    for (const { paymentId } of refund.items) {
      const storageKey = key(memberId, paymentId);
      if (refund.status === 'CANCELED' || refund.status === 'WITHDRAWN') {
        if (sessionStorage.getItem(storageKey) === refund.id) {
          sessionStorage.removeItem(storageKey);
        }
      } else {
        sessionStorage.setItem(storageKey, refund.id);
      }
    }
  } catch {
    // Browser storage may be unavailable.
  }
}

export function readRefundLink(memberId: string, paymentId: string) {
  try {
    return sessionStorage.getItem(key(memberId, paymentId));
  } catch {
    return null;
  }
}
