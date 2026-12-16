// O07 생성·자동 테스트·검수 (#103, F-GEN-005~008·010, API-05-01~05-08)
// 생성 이력·다시 생성, 3기준 결과표·질문별 판정·재테스트, 검수 채팅·최종 승인
// 생성·테스트가 도는 동안에는 4초마다 조용히 다시 불러옴 (끝나면 멈춤)
import { useCallback, useEffect } from 'react';
import { generatePath, Link, useParams } from 'react-router';
import { paths } from '../../app/router/paths';
import { useLoad } from '../../shared/hooks/useLoad';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { GenerationRunsSection } from '../../features/knowledge/GenerationRunsSection';
import { InspectionSection } from '../../features/knowledge/InspectionSection';
import { knowledgeApi } from '../../features/knowledge/knowledgeApi';
import {
  isInProgress,
  jobStatusTag,
} from '../../features/knowledge/knowledgeFormat';
import { StatusTag } from '../../features/knowledge/StatusTag';
import { TestRunSection } from '../../features/knowledge/TestRunSection';
import '../../features/chatbot/chatbot.css';
import '../../features/knowledge/knowledge.css';

const POLL_INTERVAL_MS = 4000;

export function O07GenerationPage() {
  const { jobId = '' } = useParams();
  const load = useCallback(async () => {
    const [job, generationRuns, testRuns] = await Promise.all([
      knowledgeApi.getJob(jobId),
      knowledgeApi.listGenerationRuns(jobId),
      knowledgeApi.listTestRuns(jobId),
    ]);
    return {
      job,
      generationRuns: generationRuns.items,
      testRuns: testRuns.items,
    };
  }, [jobId]);
  const { state, reload, refresh } = useLoad(
    load,
    '생성·테스트 정보를 불러오지 못했습니다.',
  );

  const polling =
    state.status === 'ready' &&
    isInProgress(
      state.data.job,
      state.data.generationRuns,
      state.data.testRuns,
    );
  useEffect(() => {
    if (!polling) return;
    const timer = setInterval(refresh, POLL_INTERVAL_MS);
    return () => clearInterval(timer);
  }, [polling, refresh]);

  return (
    <section className="bot-page kn-page">
      <p>
        <Link to={generatePath(paths.O03, { jobId })}>← 작업 상세</Link>
      </p>
      <header className="bot-page__header">
        <h1>생성·자동 테스트·검수</h1>
      </header>

      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView
          message={
            state.httpStatus === 404
              ? '작업을 찾을 수 없습니다.'
              : state.message
          }
          onRetry={state.httpStatus === 404 ? undefined : reload}
        />
      )}
      {state.status === 'ready' && (
        <>
          <p>
            현재 작업 상태:{' '}
            <StatusTag tone={jobStatusTag(state.data.job).tone}>
              {jobStatusTag(state.data.job).label}
            </StatusTag>
            {polling && (
              <span className="bot-muted" role="status">
                {' '}
                진행 중 · 자동으로 새로고침합니다
              </span>
            )}
          </p>
          <GenerationRunsSection
            job={state.data.job}
            runs={state.data.generationRuns}
            onChanged={refresh}
          />
          <TestRunSection
            job={state.data.job}
            runs={state.data.testRuns}
            onChanged={refresh}
          />
          <InspectionSection job={state.data.job} onChanged={refresh} />
        </>
      )}
    </section>
  );
}
