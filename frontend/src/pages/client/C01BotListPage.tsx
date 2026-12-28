// C01 내 챗봇 — "내 챗봇 공방" (#103, F-BOT-001·F-APP-001, API-06-01 + 진행 작업)
// 챗봇 카드 목록 / 진행 중인 제작 안내(기존 상담방으로) / 아무것도 없으면 제작 신청 안내
// 진행 작업 목록은 챗봇 목록과 따로 불러옴: 작업 목록이 실패해도 챗봇 카드는 보여 줌
import { useCallback } from 'react';
import { generatePath, Link } from 'react-router';
import { paths } from '../../app/router/paths';
import { useLoad } from '../../shared/hooks/useLoad';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { BotCard } from '../../features/chatbot/BotCard';
import { chatbotApi } from '../../features/chatbot/chatbotApi';
import { isJobInProgress } from '../../features/chatbot/chatbotFormat';
import type { BotView, JobSummary } from '../../features/chatbot/types';
import '../../features/chatbot/chatbot.css';

export function C01BotListPage() {
  const load = useCallback(async () => {
    const [bots, jobs] = await Promise.allSettled([
      chatbotApi.listWithEnded(),
      chatbotApi.listJobs(),
    ]);
    if (bots.status === 'rejected') throw bots.reason; // 챗봇 목록이 없으면 화면을 못 보여 줌
    return {
      bots: bots.value.items,
      // 작업 목록 실패(null)와 "진행 작업 없음"([])을 구분
      jobs: jobs.status === 'fulfilled' ? jobs.value.items : null,
    };
  }, []);
  const { state, reload } = useLoad(load, '챗봇 목록을 불러오지 못했습니다.');

  return (
    <section className="bot-page studio-font c01">
      <header className="bot-page__header bot-page__header--split">
        <div>
          <h1>내 챗봇</h1>
          <p className="bot-muted">
            챗봇의 운영 상태와 토큰 잔액을 확인하고, 설치 코드를 복사할 수
            있습니다.
          </p>
        </div>
        {/* 진행 중인 최초 제작이 있으면 C02가 새로 만들지 않고 기존 상담방으로 보냄 */}
        {state.status === 'ready' && state.data.bots.length > 0 && (
          <Link className="button button--primary c01__create" to={paths.C02}>
            새 챗봇 제작하기
          </Link>
        )}
      </header>

      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView message={state.message} onRetry={reload} />
      )}
      {state.status === 'ready' && <Ready {...state.data} />}
    </section>
  );
}

function Ready({ bots, jobs }: { bots: BotView[]; jobs: JobSummary[] | null }) {
  const inProgress = (jobs ?? []).filter(isJobInProgress);

  return (
    <>
      {inProgress.map((job) => (
        <div
          key={job.id}
          className="bot-notice bot-notice--progress"
          role="status"
        >
          <span className="bot-badge bot-badge--progress">제작 진행 중</span>
          <div>
            <strong>현재 단계: {job.displayStatus}</strong>
            <p>진행 상황은 상담방에서 확인하고 자료를 제출할 수 있습니다.</p>
          </div>
          <div className="bot-notice__actions">
            <Link
              className="button button--primary"
              to={generatePath(paths.C04, { roomId: job.roomId })}
            >
              상담방으로 이동
            </Link>
            <Link className="button" to={paths.C03}>
              문의 목록
            </Link>
          </div>
        </div>
      ))}

      {jobs === null && (
        <p className="bot-muted" role="status">
          진행 중인 제작 작업은 지금 확인하지 못했습니다. 새로고침해 주세요.
        </p>
      )}

      {bots.length > 0 && (
        <ul className="bot-grid bot-grid--cards">
          {bots.map((bot) => (
            <BotCard key={bot.id} initial={bot} />
          ))}
        </ul>
      )}

      {/* 발급 챗봇도 없고 진행 작업도 없을 때만 빈 목록 안내 (중복 신청 방지) */}
      {bots.length === 0 && jobs !== null && inProgress.length === 0 && (
        <div className="bot-empty">
          <span className="bot-avatar bot-avatar--large" aria-hidden="true">
            <img src="/mybot-logo.png" alt="" width={46} height={46} />
          </span>
          <h2>아직 만든 챗봇이 없습니다</h2>
          <p>
            PDF 자료로 우리 사이트만의 안내 챗봇을 만들어 보세요. 상담부터
            설치까지 함께 진행합니다.
          </p>
          <Link
            className="button button--primary bot-button--accent"
            to={paths.C02}
          >
            챗봇 제작 신청
          </Link>
        </div>
      )}
    </>
  );
}
