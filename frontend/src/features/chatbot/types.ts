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
  // 표시 설정의 현재 값 (API-06-08·C15가 입력칸을 채움). 승인 전에는 null
  welcome: string | null;
  color: string | null; // #RRGGBB
  contactText: string | null;
  contactUrl: string | null;
}

// API-06-08 요청. 보낸 항목만 바뀜(null/생략 = 그대로).
// 문의처(contactText·contactUrl)만 빈 문자열("")로 지울 수 있고, 둘 다 지우면 400
export interface BotSettingsRequest {
  siteName?: string;
  contactText?: string;
  contactUrl?: string;
  botName?: string;
  color?: string;
  welcome?: string;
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
