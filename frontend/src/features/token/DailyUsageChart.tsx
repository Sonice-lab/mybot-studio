// C09 최근 30일 일별 사용량 (#71, F-TOK-006)
// 지갑·이력과 따로 불러서, 이 부분이 실패해도 잔액·이력(P0)은 그대로 보임
// 날짜는 서버가 KST 날짜 문자열로 줌 → Date로 바꾸지 않아 브라우저 시간대 영향 없음
import { useEffect, useState } from 'react';
import {
  Bar,
  BarChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { tokenApi } from './tokenApi';
import type { TokenUsageView } from './types';

type State =
  | { status: 'loading' }
  | { status: 'error' }
  | { status: 'ready'; usage: TokenUsageView };

// "2026-12-17" → "12/17"
function shortDate(date: string): string {
  const [, month, day] = date.split('-');
  return `${Number(month)}/${Number(day)}`;
}

export function DailyUsageChart({ botId }: { botId: string }) {
  const [state, setState] = useState<State>({ status: 'loading' });
  const [reloadKey, setReloadKey] = useState(0);

  useEffect(() => {
    let cancelled = false;
    void (async () => {
      try {
        const usage = await tokenApi.getUsage(botId);
        if (!cancelled) setState({ status: 'ready', usage });
      } catch {
        if (!cancelled) setState({ status: 'error' });
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [botId, reloadKey]);

  if (state.status === 'loading') {
    return <p role="status">사용량을 불러오는 중…</p>;
  }
  if (state.status === 'error') {
    return (
      <p role="alert">
        사용량을 불러오지 못했습니다.{' '}
        <button
          type="button"
          className="button"
          onClick={() => {
            setState({ status: 'loading' });
            setReloadKey((key) => key + 1);
          }}
        >
          다시 시도
        </button>
      </p>
    );
  }

  const { usage } = state;
  if (usage.total === 0) {
    return <p>최근 30일 동안 사용한 토큰이 없습니다.</p>;
  }

  const peak = usage.days.reduce((max, day) =>
    day.used > max.used ? day : max,
  );
  return (
    <>
      <p>
        최근 30일 동안 {usage.total.toLocaleString('ko-KR')}개 사용 (가장 많은
        날 {shortDate(peak.date)} {peak.used.toLocaleString('ko-KR')}개)
      </p>
      {/* 차트는 눈으로 보는 보조 정보 → 위 문장이 화면 읽기 프로그램용 요약 */}
      <div style={{ width: '100%', height: 220 }} aria-hidden="true">
        <ResponsiveContainer>
          <BarChart
            data={usage.days}
            margin={{ top: 8, right: 8, bottom: 0, left: -16 }}
          >
            <XAxis
              dataKey="date"
              tickFormatter={shortDate}
              interval="preserveStartEnd"
              minTickGap={16}
              fontSize={12}
            />
            <YAxis allowDecimals={false} width={40} fontSize={12} />
            <Tooltip
              labelFormatter={(label) => shortDate(String(label))}
              formatter={(value) => [`${value}개`, '사용']}
            />
            <Bar dataKey="used" fill="currentColor" />
          </BarChart>
        </ResponsiveContainer>
      </div>
    </>
  );
}
