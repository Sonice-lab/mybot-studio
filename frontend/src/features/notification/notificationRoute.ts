// 알림 클릭 시 이동할 화면 주소를 정함 (#84, F-NOT-002)
// - 서버는 "무슨 알림(type)"과 "대상(resourceType, resourceId)"만 주고, 주소는 화면이 정함
// - 같은 대상이라도 보는 사람(고객·운영자)과 알림 종류에 따라 화면이 다름
// - 이동할 곳을 알 수 없으면 null → 클릭해도 이동하지 않음 (알림은 그대로 보임)
import { generatePath } from 'react-router';
import { paths } from '../../app/router/paths';
import type { Role } from '../../shared/types/member';
import type { NotificationView } from './types';

type Resolver = (resourceId: string) => string;

// 운영자: 알림 종류별 화면
const ADMIN_BY_TYPE: Record<string, Resolver> = {
  PRODUCTION_REQUESTED: (id) => generatePath(paths.O03, { jobId: id }),
  SUBMISSION_COMPLETED: (id) => generatePath(paths.O05, { jobId: id }),
  GENERATION_FAILED: (id) => generatePath(paths.O07, { jobId: id }),
  AUTO_TEST_FAILED: (id) => generatePath(paths.O07, { jobId: id }),
  REFUND_REQUESTED: (id) => generatePath(paths.O09, { refundId: id }),
  PAYMENT_RECEIVED: (id) => generatePath(paths.O07, { jobId: id }),
  INSPECTION_READY: (id) => generatePath(paths.O07, { jobId: id }),
};

// 고객: 알림 종류별 화면
const CLIENT_BY_TYPE: Record<string, Resolver> = {
  SUBMISSION_REQUESTED: (id) => generatePath(paths.C05, { jobId: id }),
  REVISION_REQUESTED: (id) => generatePath(paths.C05, { jobId: id }),
  QUOTE_OFFERED: (id) => generatePath(paths.C06, { jobId: id }),
  PAYMENT_COMPLETED: () => paths.C11,
  PRODUCTION_COMPLETED: () => paths.C01,
  TOKEN_LOW: (id) => generatePath(paths.C09, { botId: id }),
  TOKEN_EMPTY: (id) => generatePath(paths.C09, { botId: id }),
  REFUND_RESULT: (id) => generatePath(paths.C12, { refundId: id }),
};

// 대상 종류가 기대와 다르면 이동하지 않음 (예: 예전에 견적 ID로 저장된 QUOTE 알림은
// 작업 번호를 알 수 없어 고객 상담 내역으로 보냄)
const EXPECTED_RESOURCE: Record<string, string> = {
  PRODUCTION_REQUESTED: 'PRODUCTION_JOB',
  SUBMISSION_COMPLETED: 'PRODUCTION_JOB',
  GENERATION_FAILED: 'PRODUCTION_JOB',
  AUTO_TEST_FAILED: 'PRODUCTION_JOB',
  REFUND_REQUESTED: 'REFUND_REQUEST',
  PAYMENT_RECEIVED: 'PRODUCTION_JOB',
  INSPECTION_READY: 'PRODUCTION_JOB',
  SUBMISSION_REQUESTED: 'PRODUCTION_JOB',
  REVISION_REQUESTED: 'PRODUCTION_JOB',
  QUOTE_OFFERED: 'PRODUCTION_JOB',
  PAYMENT_COMPLETED: 'PAYMENT',
  PRODUCTION_COMPLETED: 'PRODUCTION_JOB',
  TOKEN_LOW: 'BOT',
  TOKEN_EMPTY: 'BOT',
  REFUND_RESULT: 'REFUND_REQUEST',
};

export function notificationPath(
  role: Role,
  item: Pick<NotificationView, 'type' | 'resourceType' | 'resourceId'>,
): string | null {
  const table = role === 'ADMIN' ? ADMIN_BY_TYPE : CLIENT_BY_TYPE;
  const resolve = table[item.type];
  if (!resolve) return null;

  const expected = EXPECTED_RESOURCE[item.type];
  if (expected !== item.resourceType) {
    // 예전 견적 알림(QUOTE)은 작업 번호가 없으므로 상담 내역으로 안내
    if (role !== 'ADMIN' && item.type === 'QUOTE_OFFERED') {
      return paths.C03;
    }
    return null;
  }
  return resolve(item.resourceId);
}
