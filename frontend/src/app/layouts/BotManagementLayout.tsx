import { useCallback } from 'react';
import { generatePath, Link, Navigate, Outlet, useMatch, useParams } from 'react-router';
import { paths } from '../router/paths';
import { ApiError } from '../../shared/api/ApiError';
import { useLoad } from '../../shared/hooks/useLoad';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { BotStatusBadge } from '../../features/chatbot/BotStatusBadge';
import { BotTabs } from '../../features/chatbot/BotTabs';
import { chatbotApi } from '../../features/chatbot/chatbotApi';
import { botTitle } from '../../features/chatbot/chatbotFormat';
import '../../features/chatbot/chatbot.css';

export function BotManagementLayout() {
  const { botId = '' } = useParams();
  return <BotManagement key={botId} botId={botId} />;
}

function BotManagement({ botId }: { botId: string }) {
  const tokens = useMatch(paths.C09);
  const load = useCallback(async () => {
    try {
      return await chatbotApi.get(botId);
    } catch (error) {
      if (!(error instanceof ApiError) || error.status !== 404) throw error;
      const bots = await chatbotApi.listWithEnded();
      const ended = bots.items.find((bot) => bot.id === botId && bot.lifecycle === 'REVOKED');
      if (!ended) throw error;
      return ended;
    }
  }, [botId]);
  const { state, reload, update } = useLoad(
    load,
    '챗봇 정보를 불러오지 못했습니다.',
  );

  return (
    <section className="bot-page c07">
      <header className="bot-page__header bot-page__header--split">
        <div className="bot-page__header--row">
          <h1>{state.status === 'ready' ? botTitle(state.data) : '챗봇 상세'}</h1>
          {state.status === 'ready' && (
            <>
              {state.data.siteName && (
                <p className="bot-muted">{state.data.siteName}</p>
              )}
              <BotStatusBadge bot={state.data} />
            </>
          )}
        </div>
        <Link className="button" to={paths.C01}>내 챗봇</Link>
      </header>
      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView
          message={
            state.httpStatus === 404
              ? '챗봇을 찾을 수 없습니다.'
              : state.message
          }
          onRetry={state.httpStatus === 404 ? undefined : reload}
        />
      )}
      {state.status === 'ready' && (
        <>
          {state.data.lifecycle !== 'REVOKED' && <BotTabs botId={botId} />}
          {state.data.lifecycle === 'REVOKED' && !tokens ? (
            <Navigate to={generatePath(paths.C09, { botId })} replace />
          ) : (
            <Outlet context={{ bot: state.data, update }} />
          )}
        </>
      )}
    </section>
  );
}
