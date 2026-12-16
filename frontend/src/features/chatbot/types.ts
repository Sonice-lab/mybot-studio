// 챗봇 관리 화면(C01·C07·C08)에서 쓰는 서버 응답 모양 (API 명세 14장, 백엔드 chatbot/dto)
// ID는 BIGINT라 문자열로 옴

export type BotLifecycle =
  'PROVISIONING' | 'ISSUED' | 'REVOKED' | (string & {});

// API-06-01·02·07
export interface BotView {
  id: string;
  botName: string | null;
  siteName: string | null;
  lifecycle: BotLifecycle;
  manualActive: boolean; // 고객이 켜 둔 상태
  refundBlocked: boolean; // 최초 환불 접수로 막힘
  serviceAvailable: boolean; // 실제로 방문자에게 답할 수 있는 상태
  activeVersionId: string | null;
}

// API-06-03
export interface InstallationView {
  publicId: string;
  scriptCode: string;
  origins: string[];
}

// API-06-04·05
export interface OriginView {
  id: string;
  origin: string;
}

// GET /production-jobs 목록 항목 (C01의 진행 작업 안내용으로 필요한 것만)
export interface JobSummary {
  id: string;
  kind: string;
  botId: string;
  roomId: string;
  status: string;
  displayStatus: string;
}

export interface Page<T> {
  items: T[];
  nextCursor: string | null;
}
