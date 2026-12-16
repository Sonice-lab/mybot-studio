// 챗봇·제작 작업 상태를 화면 문구로 바꿈 (화면 설계 10장, 업무 규칙 상태 매핑)
import type { BotView, JobSummary } from './types';

export type StatusTone = 'on' | 'off' | 'warn';

// 운영 상태 한 줄. 위에서부터 먼저 맞는 것 (환불 제한이 꺼짐보다 우선)
export function botStatus(bot: BotView): { label: string; tone: StatusTone } {
  if (bot.lifecycle === 'REVOKED') return { label: '종료됨', tone: 'off' };
  if (bot.lifecycle !== 'ISSUED') return { label: '승인 전', tone: 'warn' };
  if (bot.refundBlocked) {
    return { label: '환불 진행 중 · 사용 제한', tone: 'warn' };
  }
  if (!bot.manualActive) return { label: '꺼짐', tone: 'off' };
  return bot.serviceAvailable
    ? { label: '운영 중', tone: 'on' }
    : { label: '사용 불가', tone: 'warn' };
}

// 설치·충전은 최초 승인 뒤에만 (화면 설계 10장 C07/C08)
export function isIssued(bot: BotView): boolean {
  return bot.lifecycle === 'ISSUED';
}

export function botTitle(bot: BotView): string {
  return bot.botName || bot.siteName || `챗봇 ${bot.id}`;
}

// 끝난 작업(제작 완료·취소·환불 완료)은 "진행 중"이 아님
const FINISHED_JOB_STATUSES = ['COMPLETED', 'CANCELED', 'REFUNDED'];

export function isJobInProgress(job: JobSummary): boolean {
  return !FINISHED_JOB_STATUSES.includes(job.status);
}

export function formatCount(value: number): string {
  return `${value.toLocaleString('ko-KR')}개`;
}
