// 메뉴 목록 한곳에 모음 — 사이드 메뉴와 서비스 소개(P01) 헤더의 "내 메뉴·관리자 메뉴"가 같은 목록을 씀
import type { MenuItem } from '../../shared/ui/layouts/SideMenu';
import { paths } from '../router/paths';

// 고객 사이드 메뉴 7개 (화면 설계 2장, 공지 C18 추가 #227)
export const CLIENT_MENU: MenuItem[] = [
  { label: '내 챗봇', to: paths.C01 },
  { label: '제작 신청', to: paths.C02 },
  { label: '문의', to: paths.C03 },
  { label: '토큰 결제', to: paths.C10 },
  { label: '결제 및 환불', to: paths.C11 },
  { label: '회원정보', to: paths.C16 },
  { label: '공지', to: paths.C18 }, // C18 (#227)
];

// 운영자 사이드 메뉴 6개 (화면 설계 2장, 업무 규칙 3.3, 공지 O16 추가 #227)
export const ADMIN_MENU: MenuItem[] = [
  { label: '대시보드', to: paths.O01, end: true },
  { label: '제작', to: paths.O02 },
  { label: '문의', to: paths.O13 },
  { label: '결제', to: paths.O10 },
  { label: '환불', to: paths.O08 },
  { label: '공지', to: paths.O16 }, // O16 (#227)
];

// 서비스 소개(P01) 안의 구역. #뒤 이름은 P01ServiceIntroPage 의 section id
export const INTRO_MENU: MenuItem[] = [
  { label: '서비스 소개', to: `${paths.P01}#intro-hero` },
  { label: '분야별 활용', to: `${paths.P01}#intro-fields` },
  { label: '제작 과정', to: `${paths.P01}#intro-steps` },
  { label: '요금 및 토큰', to: `${paths.P01}#intro-tokens` },
];
