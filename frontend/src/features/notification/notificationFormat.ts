// 알림을 화면 문구로 바꿈 (서버 값과 화면 문구 분리, conventions 5장)

const TITLES: Record<string, string> = {
  // 운영자 대상
  PRODUCTION_REQUESTED: '새 제작 신청',
  SUBMISSION_COMPLETED: '자료 제출 완료',
  GENERATION_FAILED: '지식 생성 실패',
  AUTO_TEST_FAILED: '자동 테스트 미통과',
  REFUND_REQUESTED: '새 환불 신청',
  PAYMENT_RECEIVED: '결제 완료',
  INSPECTION_READY: '검수 대기',
  // 고객 대상
  SUBMISSION_REQUESTED: '자료 제출 요청',
  REVISION_REQUESTED: '자료 보완 요청',
  QUOTE_OFFERED: '견적 안내',
  PAYMENT_COMPLETED: '결제 완료',
  PRODUCTION_COMPLETED: '제작 완료',
  TOKEN_LOW: '토큰 부족',
  TOKEN_EMPTY: '토큰 소진',
  REFUND_RESULT: '환불 결과',
  PRODUCTION_IMPOSSIBLE: '제작 불가 안내',
};

export function notificationTitle(type: string): string {
  return TITLES[type] ?? '알림'; // 모르는 종류는 일반 제목
}

const DATE_TIME = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul',
  dateStyle: 'short',
  timeStyle: 'short',
});

// 서버는 UTC → 한국 시간으로 표시 (conventions 4장)
export function formatNotificationTime(iso: string): string {
  const date = new Date(iso);
  return Number.isNaN(date.getTime()) ? '' : DATE_TIME.format(date);
}

// 배지 숫자: 100 이상은 99+
export function formatBadgeCount(count: number): string {
  return count > 99 ? '99+' : String(count);
}
