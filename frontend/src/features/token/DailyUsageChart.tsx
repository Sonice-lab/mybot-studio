// C09 최근 30일 일별 사용량 (#71, F-TOK-006)
// 지갑·이력과 따로 불러서, 이 부분이 실패해도 잔액·이력(P0)은 그대로 보임
// 날짜는 서버가 KST 날짜 문자열로 줌 → Date로 바꾸지 않아 브라우저 시간대 영향 없음
import { useEffect, useState } from 'react';
import {
  Bar,
  BarChart,
  ResponsiveContainer,
  Tooltip,
  useChartWidth,
  useYAxisScale,
  type TooltipContentProps,
  XAxis,
  YAxis,
} from 'recharts';
import { tokenApi } from './tokenApi';
import type { TokenUsageView } from './types';

function UsageTooltip({ active, coordinate, label, payload }: TooltipContentProps) {
  const chartWidth = useChartWidth() ?? 0;
  const scale = useYAxisScale();
  const used = payload[0]?.value;
  if (!active || !coordinate || typeof used !== 'number') return null;

  // 사용량이 0이면 막대가 렌더링되지 않으므로 축에서 직접 위치를 구한다.
  const top = scale?.(used);
  if (top == null) return null;
  const width = Math.min(220, chartWidth);
  const left = Math.max(0, Math.min(coordinate.x - width / 2, chartWidth - width));
  return (
    <div
      style={{
        position: 'absolute',
        top: top - 36,
        left,
        width,
        textAlign: 'center',
        fontSize: 14,
        lineHeight: '32px',
        whiteSpace: 'nowrap',
      }}
    >
      {label} · 사용 {used.toLocaleString('ko-KR')}개
    </div>
  );
}

type State =
  | { status: 'loading' }
  | { status: 'error' }
  | { status: 'ready'; usage: TokenUsageView };

export function DailyUsageChart({ botId }: { botId: string }) {
  const [state, setState] = useState<State>({ status: 'loading' });
  const [compact, setCompact] = useState(false);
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
        날 {peak.date} {peak.used.toLocaleString('ko-KR')}개)
      </p>
      {/* 차트는 눈으로 보는 보조 정보 → 위 문장이 화면 읽기 프로그램용 요약 */}
      <div style={{ width: '100%', height: compact ? 270 : 252 }} aria-hidden="true">
        <ResponsiveContainer
          onResize={(width) => setCompact((width - 44) / usage.days.length < 32)}
        >
          <BarChart
            data={usage.days}
            margin={{ top: 40, right: 20, bottom: 0, left: -16 }}
          >
            <XAxis
              dataKey="date"
              interval={0}
              height={compact ? 48 : 30}
              tick={({ x, y, index, payload }) => {
                // 매일 눈금선을 그리고 날짜 글자만 이틀 간격과 마지막 날에 표시한다.
                const last = index === usage.days.length - 1;
                if (index % 2 !== 0 && !last) return <g />;

                const date = String(payload.value);
                const previous = usage.days[index - (index % 2 === 0 ? 2 : 1)];
                const showMonth = date.slice(0, 7) !== previous?.date.slice(0, 7);
                const lower = compact && (showMonth || last);
                return (
                  <text
                    x={x}
                    y={Number(y) + (lower ? 30 : 12)}
                    textAnchor="middle"
                    fontSize={12}
                    fontWeight={showMonth ? 700 : 400}
                    fill="var(--color-text-muted)"
                  >
                    {showMonth ? date.slice(5).replace('-', '.') : date.slice(8)}
                  </text>
                );
              }}
            />
            <YAxis allowDecimals={false} width={40} fontSize={12} />
            <Tooltip
              cursor={false}
              position={{ x: 0, y: 0 }}
              isAnimationActive={false}
              content={UsageTooltip}
            />
            <Bar
              dataKey="used"
              fill="#9ca3af"
              activeBar={{ fill: 'var(--color-primary-strong)' }}
            />
          </BarChart>
        </ResponsiveContainer>
      </div>
    </>
  );
}
