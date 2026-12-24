// 화면 ID → 주소 (주소는 문서에 없어 #27에서 제안한 값, 변경 시 이 파일만 수정)
// 화면에서는 문자열 대신 이 상수를 사용. 주소에 값이 들어가면 react-router의 generatePath 사용
//   예) generatePath(paths.C04, { roomId })
// P1 화면(C13~C17, O11·O12·O14·O15)은 1차 범위가 아니라 없음 (C16은 시연 B로 수정만 추가)

import type { Role } from '../../shared/types/member';

export const paths = {
  // 공개
  P01: '/', // 서비스 소개
  P02: '/login', // 공통 Google 로그인
  P04: '/profile', // 필수정보 입력 (고객, PROFILE_REQUIRED)
  FORBIDDEN: '/forbidden', // 접근 불가

  // 고객
  C01: '/app/bots', // 내 챗봇
  C02: '/app/production/new', // 제작 신청
  C03: '/app/consultations', // 상담 내역
  C04: '/app/consultations/:roomId', // 제작 상담방
  C05: '/app/jobs/:jobId/submission', // 자료 제출·재제출
  C06: '/app/jobs/:jobId/payment', // 제작 결제
  C07: '/app/bots/:botId', // 챗봇 통합 관리
  C08: '/app/bots/:botId/install', // 설치 코드 및 도메인
  C09: '/app/bots/:botId/tokens', // 토큰 관리
  C10: '/app/token-purchase', // 토큰 결제 (독립 메뉴)
  C11: '/app/payments', // 결제 및 환불 내역
  C12: '/app/refunds/:refundId', // 환불 신청·상세
  C15: '/app/bots/:botId/settings', // 챗봇 표시 설정 (이름·색상·환영 문구·문의처)
  C16: '/app/me', // 회원정보 (1차는 수정만, 탈퇴는 P1)
  C18: '/app/notices', // 공지 목록 (#227)
  C18_DETAIL: '/app/notices/:postId', // 공지 상세·댓글

  // 운영자
  O01: '/admin', // 대시보드
  O02: '/admin/jobs', // 제작
  O03: '/admin/jobs/:jobId', // 제작 작업 상세
  O05: '/admin/jobs/:jobId/submissions', // 제출 자료 검토
  O06: '/admin/jobs/:jobId/quote', // 견적 등록
  O07: '/admin/jobs/:jobId/generation', // 생성·자동 테스트·검수
  O13: '/admin/inquiries', // 문의
  O04: '/admin/inquiries/:roomId', // 제작 문의 채팅방
  O08: '/admin/refunds', // 환불
  O09: '/admin/refunds/:refundId', // 환불 상세
  O10: '/admin/payments', // 결제 관리
  O10_DETAIL: '/admin/payments/:orderId', // 결제 상세
  O16: '/admin/notices', // 공지 목록 (#227)
  O16_DETAIL: '/admin/notices/:postId', // 공지 상세·댓글 관리
  O17_NEW: '/admin/notices/new', // 공지 작성 (O17)
  O17_EDIT: '/admin/notices/:postId/edit', // 공지 수정 (O17)
} as const;

// 역할별 첫 화면: 고객 C01 내 챗봇, 운영자 O01 대시보드 (화면 설계 9장)
export function homePath(role: Role): string {
  return role === 'ADMIN' ? paths.O01 : paths.C01;
}
