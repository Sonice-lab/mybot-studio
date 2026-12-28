// 라우트 표 — 화면 하나에 한 줄
// ★ 규칙: 자기 화면 줄만 수정. 다른 사람 줄·구조(가드·레이아웃)는 건드리지 않음
//         새 하위 화면이 필요하면 이슈 댓글로 먼저 알리고 한 줄만 추가
// 주소는 paths.ts, 접근 검사는 RouteGuard.tsx (가드 → 레이아웃 → 화면 순서로 감쌈)

import { createBrowserRouter, Navigate, RouterProvider } from 'react-router';
import { AdminLayout } from '../layouts/AdminLayout';
import { ClientLayout } from '../layouts/ClientLayout';
import { PublicLayout } from '../layouts/PublicLayout';
import { PublicOnly, RequireProfileStep, RequireRole } from './RouteGuard';
import { paths } from './paths';

import { ForbiddenPage } from '../../pages/public/ForbiddenPage';
import { NotFoundPage } from '../../pages/public/NotFoundPage';
import { P01ServiceIntroPage } from '../../pages/public/P01ServiceIntroPage';
import { P02LoginPage } from '../../pages/public/P02LoginPage';

import { P04ProfilePage } from '../../pages/client/P04ProfilePage';
import { C01BotListPage } from '../../pages/client/C01BotListPage';
import { C02ProductionRequestPage } from '../../pages/client/C02ProductionRequestPage';
import { C03ConsultationListPage } from '../../pages/client/C03ConsultationListPage';
import { C04ConsultationRoomPage } from '../../pages/client/C04ConsultationRoomPage';
import { C05SubmissionPage } from '../../pages/client/C05SubmissionPage';
import { C06ProductionPaymentPage } from '../../pages/client/C06ProductionPaymentPage';
import { BotManagementLayout } from '../layouts/BotManagementLayout';
import { C07BotManagePage } from '../../pages/client/C07BotManagePage';
import { C15BotSettingsPage } from '../../pages/client/C15BotSettingsPage';
import { C08InstallPage } from '../../pages/client/C08InstallPage';
import { C09TokenPage } from '../../pages/client/C09TokenPage';
import { C10TokenPurchasePage } from '../../pages/client/C10TokenPurchasePage';
import { C11PaymentHistoryPage } from '../../pages/client/C11PaymentHistoryPage';
import { C12RefundPage } from '../../pages/client/C12RefundPage';
import { C16MyPage } from '../../pages/client/C16MyPage';
import { C18NoticeListPage } from '../../pages/client/C18NoticeListPage';
import { C18NoticeDetailPage } from '../../pages/client/C18NoticeDetailPage';

import { O01DashboardPage } from '../../pages/admin/O01DashboardPage';
import { O02JobListPage } from '../../pages/admin/O02JobListPage';
import { O03JobDetailPage } from '../../pages/admin/O03JobDetailPage';
import { O04InquiryRoomPage } from '../../pages/admin/O04InquiryRoomPage';
import { O05SubmissionReviewPage } from '../../pages/admin/O05SubmissionReviewPage';
import { O06QuotePage } from '../../pages/admin/O06QuotePage';
import { O07GenerationPage } from '../../pages/admin/O07GenerationPage';
import { O08RefundListPage } from '../../pages/admin/O08RefundListPage';
import { O09RefundDetailPage } from '../../pages/admin/O09RefundDetailPage';
import { O10PaymentManagePage } from '../../pages/admin/O10PaymentManagePage';
import { O10PaymentDetailPage } from '../../pages/admin/O10PaymentDetailPage';
import { O13InquiryListPage } from '../../pages/admin/O13InquiryListPage';
import { O16NoticeListPage } from '../../pages/admin/O16NoticeListPage';
import { O16NoticeDetailPage } from '../../pages/admin/O16NoticeDetailPage';
import { O17NoticeFormPage } from '../../pages/admin/O17NoticeFormPage';

const router = createBrowserRouter([
  // ---- 공개 (사이드 메뉴 없음) ----
  {
    element: <PublicLayout />,
    children: [
      { path: paths.P01, element: <P01ServiceIntroPage /> }, // #25
      {
        element: <PublicOnly />,
        children: [{ path: paths.P02, element: <P02LoginPage /> }],
      }, // #10
      {
        element: <RequireProfileStep />,
        children: [{ path: paths.P04, element: <P04ProfilePage /> }],
      }, // #26
      { path: paths.FORBIDDEN, element: <ForbiddenPage /> },
      // 없는 주소 — 다른 주소가 하나도 맞지 않을 때만 사용. 공개 헤더(로그아웃)를 같이 씀
      { path: '*', element: <NotFoundPage /> },
    ],
  },

  // ---- 고객 (/app/*) ----
  {
    element: <RequireRole role="CLIENT" />,
    children: [
      {
        element: <ClientLayout />,
        children: [
          { path: '/app', element: <Navigate to={paths.C01} replace /> }, // #294 /app만 입력하면 내 챗봇으로
          { path: paths.C01, element: <C01BotListPage /> },
          { path: paths.C02, element: <C02ProductionRequestPage /> },
          { path: paths.C03, element: <C03ConsultationListPage /> },
          { path: paths.C04, element: <C04ConsultationRoomPage /> },
          { path: paths.C05, element: <C05SubmissionPage /> },
          { path: paths.C06, element: <C06ProductionPaymentPage /> },
          {
            path: paths.C07,
            element: <BotManagementLayout />,
            children: [
              { index: true, element: <C07BotManagePage /> },
              { path: paths.C08, element: <C08InstallPage /> },
              { path: paths.C09, element: <C09TokenPage /> },
              { path: paths.C15, element: <C15BotSettingsPage /> },
            ],
          },
          { path: paths.C10, element: <C10TokenPurchasePage /> },
          { path: paths.C11, element: <C11PaymentHistoryPage /> },
          { path: paths.C12, element: <C12RefundPage /> },
          { path: paths.C16, element: <C16MyPage /> },
          { path: paths.C18, element: <C18NoticeListPage /> }, // #227
          { path: paths.C18_DETAIL, element: <C18NoticeDetailPage /> }, // #227
        ],
      },
    ],
  },

  // ---- 운영자 (/admin/*) ----
  {
    element: <RequireRole role="ADMIN" />,
    children: [
      {
        element: <AdminLayout />,
        children: [
          { path: paths.O01, element: <O01DashboardPage /> },
          { path: paths.O02, element: <O02JobListPage /> },
          { path: paths.O03, element: <O03JobDetailPage /> },
          { path: paths.O05, element: <O05SubmissionReviewPage /> },
          { path: paths.O06, element: <O06QuotePage /> },
          { path: paths.O07, element: <O07GenerationPage /> },
          { path: paths.O13, element: <O13InquiryListPage /> },
          { path: paths.O04, element: <O04InquiryRoomPage /> },
          { path: paths.O08, element: <O08RefundListPage /> },
          { path: paths.O09, element: <O09RefundDetailPage /> },
          { path: paths.O10, element: <O10PaymentManagePage /> },
          { path: paths.O10_DETAIL, element: <O10PaymentDetailPage /> },
          { path: paths.O16, element: <O16NoticeListPage /> }, // #227
          { path: paths.O17_NEW, element: <O17NoticeFormPage /> }, // #227
          { path: paths.O17_EDIT, element: <O17NoticeFormPage /> }, // #227
          { path: paths.O16_DETAIL, element: <O16NoticeDetailPage /> }, // #227
        ],
      },
    ],
  },
]);

export function AppRouter() {
  return <RouterProvider router={router} />;
}
