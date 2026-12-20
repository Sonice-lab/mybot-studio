// C02 제작 신청 판단·문구 (원시 status 비교 없이 displayStatus로 판단)
import { ApiError } from '../../shared/api/ApiError';
import type { InitialJobView } from './productionRequestApi';

// 서버가 종료된 최초 작업에 붙여 주는 표시 문구
export const TERMINAL_DISPLAY_STATUSES = [
  '제작 완료',
  '신청 취소',
  '환불 완료',
] as const;

export function isTerminalDisplayStatus(displayStatus: string): boolean {
  return (TERMINAL_DISPLAY_STATUSES as readonly string[]).includes(
    displayStatus,
  );
}

// 최신순 목록에서 종료 문구가 아닌 첫 항목 = 진행 중인 최초 작업
export function findActiveInitialJob(
  jobs: InitialJobView[],
): InitialJobView | null {
  return jobs.find((job) => !isTerminalDisplayStatus(job.displayStatus)) ?? null;
}

export function hasFinishedInitialJob(jobs: InitialJobView[]): boolean {
  return jobs.some((job) => isTerminalDisplayStatus(job.displayStatus));
}

export const CONFLICT_NOTICE =
  '이미 진행 중인 최초 제작 작업이 있습니다. 기존 제작 상담방에서 이어서 진행해 주세요.';
export const CONFLICT_NOT_FOUND_NOTICE =
  '상담 내역에서 기존 제작 상담방을 확인해 주세요.';
export const FINISHED_NOTICE =
  '이전에 종료된 제작 신청 내역이 있습니다. 상담하기를 누르면 새 챗봇 제작 상담방이 열립니다.';

export interface ApplyFailure {
  // null이면 공통 처리(로그인·필수정보 이동)에 맡기고 배너를 띄우지 않음
  message: string | null;
  conflict: boolean; // 409: 기존 작업을 다시 조회해 카드로 전환
  recheck: boolean; // 네트워크 오류: 서버 반영 여부 다시 확인 제공
}

// API-03-01 오류 코드별 안내 (명세서 8.3)
export function toApplyFailure(error: unknown): ApplyFailure {
  if (!(error instanceof ApiError)) {
    return {
      message: '제작 신청을 완료하지 못했습니다. 잠시 후 다시 시도해 주세요.',
      conflict: false,
      recheck: false,
    };
  }
  const plain = (message: string | null): ApplyFailure => ({
    message,
    conflict: false,
    recheck: false,
  });
  if (error.status === 0) {
    return {
      message:
        '서버에 연결할 수 없습니다. 신청이 이미 접수되었는지 확인한 뒤 다시 시도해 주세요.',
      conflict: false,
      recheck: true,
    };
  }
  if (error.status === 409 && error.code === 'INITIAL_JOB_EXISTS') {
    return { message: CONFLICT_NOTICE, conflict: true, recheck: false };
  }
  if (error.status === 401 || error.code === 'PROFILE_REQUIRED') {
    return plain(null);
  }
  if (error.status === 403) {
    return plain(
      '제작 신청을 진행할 권한이 없습니다. 페이지를 새로고침한 뒤 다시 확인해 주세요.',
    );
  }
  if (error.status === 404) {
    return plain(
      '계정 워크스페이스 정보를 찾지 못했습니다. 페이지를 새로고침한 뒤 다시 시도해 주세요.',
    );
  }
  if (error.status === 400) {
    return plain(
      '제작 신청 요청을 처리하지 못했습니다. 페이지를 새로고침한 뒤 다시 시도해 주세요.',
    );
  }
  return plain(
    '일시적인 오류로 제작 신청을 완료하지 못했습니다. 잠시 후 다시 시도해 주세요.',
  );
}

// API-03-02 초기 조회 오류 안내 (명세서 8.2). 다시 시도 가능 여부 함께 반환
export function toLoadFailure(httpStatus: number): {
  message: string;
  retry: boolean;
} {
  if (httpStatus === 403) {
    return { message: '제작 신청 정보를 확인할 권한이 없습니다.', retry: false };
  }
  if (httpStatus === 400) {
    return {
      message:
        '제작 신청 정보를 불러오지 못했습니다. 페이지를 새로고침해 주세요.',
      retry: true,
    };
  }
  return {
    message:
      '제작 신청 정보를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.',
    retry: true,
  };
}

// 제작 절차 안내 문구 (숫자는 C05 검증 상수·견적 유효기간·승인 시 기본 토큰과 일치)
export const PROCESS_STEPS: { title: string; detail: string }[] = [
  {
    title: '1:1 상담방 개설',
    detail: '상담하기를 누르면 전용 제작 상담방이 바로 열립니다.',
  },
  {
    title: 'PDF 자료 제출',
    detail:
      '운영자가 자료 제출을 요청하면 PDF(최대 20MB·100쪽 이하, 텍스트 복사 가능)와 사이트명·문의처·테스트 질문 5개 이상을 제출합니다.',
  },
  {
    title: '견적 및 결제',
    detail:
      '운영자가 자료를 검토해 유효기간 7일의 견적을 안내하면, 금액과 산정 사유를 확인하고 동의한 뒤 결제합니다.',
  },
  {
    title: '자동 생성·테스트',
    detail: '결제가 확인되면 챗봇을 만들고 자동 테스트를 진행합니다.',
  },
  {
    title: '운영자 최종 검수',
    detail: '운영자가 품질을 검수하고 최종 승인하면 기본 토큰 100개가 지급됩니다.',
  },
  {
    title: '원클릭 코드 설치',
    detail: '설치 코드를 복사해 사이트에 붙여 넣으면 챗봇을 쓸 수 있습니다.',
  },
];

export const PRECAUTIONS: string[] = [
  '자료 제출은 운영자의 제출 요청 이후 자료 제출 화면에서 진행합니다.',
  '진행 중인 최초 제작은 한 건만 신청할 수 있으며, 완료·취소·환불 완료 후 새로 신청할 수 있습니다.',
  '제출할 PDF에 개인정보·민감정보가 포함되지 않도록 미리 확인해 주세요.',
  '결제 전에는 상담방에서 신청을 취소할 수 있습니다.',
];
