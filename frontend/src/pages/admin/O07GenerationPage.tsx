// O07 생성·자동 테스트·검수 (#103, F-GEN-005~008·010, API-05-01~05-08)
// 생성 이력·다시 생성, 3기준 결과표·질문별 판정·재테스트, 검수 채팅·최종 승인
// 생성·테스트가 도는 동안에는 4초마다 조용히 다시 불러옴 (끝나면 멈춤)
import { useCallback, useEffect, useRef } from 'react';
import { generatePath, Link, useLocation, useParams, useSearchParams } from 'react-router';
import { paths } from '../../app/router/paths';
import { useAuth } from '../../app/providers/useAuth';
import { assigneeText, isOtherAdmin } from '../../features/production/jobDetailFormat';
import { ImpossiblePanel } from '../../features/production/ImpossiblePanel';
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
import type { TestRun } from '../../features/knowledge/types';
import '../../features/chatbot/chatbot.css';
import '../../features/knowledge/knowledge.css';
import '../../features/production/jobDetail.css';
import './O07GenerationPage.css';

const POLL_INTERVAL_MS = 4000;
const managementTabs = [
  { key: 'test', label: '자동 테스트' },
  { key: 'inspection', label: '검수 및 승인' },
] as const;

async function listAllTestRuns(jobId: string): Promise<TestRun[]> {
  const runs: TestRun[] = [];
  const seenCursors = new Set<string>();
  let cursor: string | undefined;
  for (;;) {
    const page = await knowledgeApi.listTestRuns(jobId, cursor);
    runs.push(...page.items);
    if (!page.nextCursor) return runs;
    if (seenCursors.has(page.nextCursor)) {
      throw new Error('Test run cursor did not advance');
    }
    seenCursors.add(page.nextCursor);
    cursor = page.nextCursor;
  }
}

export function O07GenerationPage() {
  const { jobId = '' } = useParams();
  const { me } = useAuth();
  const [params, setParams] = useSearchParams();
  const { hash } = useLocation();
  const inspectionTabRef = useRef<HTMLButtonElement>(null);
  const activeTab = params.get('tab') === 'inspection' ? 'inspection' : 'test';
  const setActiveTab = (tab: (typeof managementTabs)[number]['key']) => {
    const next = new URLSearchParams(params);
    if (tab === 'inspection') next.set('tab', tab);
    else next.delete('tab');
    setParams(next, { replace: true, preventScrollReset: true });
  };
  const load = useCallback(async () => {
    const [job, generationRuns, testRuns] = await Promise.all([
      knowledgeApi.getJob(jobId),
      knowledgeApi.listGenerationRuns(jobId),
      listAllTestRuns(jobId),
    ]);
    return {
      job,
      generationRuns: generationRuns.items,
      testRuns,
    };
  }, [jobId]);
  const { state, reload, refresh } = useLoad(
    load,
    '생성·테스트 정보를 불러오지 못했습니다.',
  );

  const ready = state.status === 'ready';
  useEffect(() => {
    if (!ready || activeTab !== 'inspection' || hash !== '#o07-tab-inspection') return;
    const tab = inspectionTabRef.current;
    tab?.focus({ preventScroll: true });
    tab?.scrollIntoView({ block: 'start' });
  }, [activeTab, hash, jobId, ready]);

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
    <section className="bot-page kn-page o07-page">
      <header className="o07-header">
        <h1>생성 관리</h1>
        <div className="o07-header-actions">
          <Link className="button o07-back" to={generatePath(paths.O03, { jobId })}>
            작업 상세
          </Link>
          {state.status === 'ready' && (
            <Link
              className="button button--primary o07-room-link"
              to={generatePath(paths.O04, { roomId: state.data.job.roomId })}
            >
              상담방으로 이동
            </Link>
          )}
        </div>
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
          <dl className="o07-summary">
            <div>
              <dt>작업</dt>
              <dd>#{state.data.job.id}</dd>
            </div>
            <div>
              <dt>상태</dt>
              <dd>
                <StatusTag tone={jobStatusTag(state.data.job).tone}>
                  {jobStatusTag(state.data.job).label}
                </StatusTag>
              </dd>
            </div>
            <div>
              <dt>담당 운영자</dt>
              <dd>{assigneeText(state.data.job.assignedAdminId, me?.id)}</dd>
            </div>
            {polling && (
              <div className="o07-polling">
                <dt>진행 안내</dt>
                <dd role="status">진행 중 · 자동으로 새로고침합니다</dd>
              </div>
            )}
          </dl>
          <GenerationRunsSection
            job={state.data.job}
            runs={state.data.generationRuns}
            onChanged={refresh}
          />
          <ImpossiblePanel
            key={state.data.job.id}
            jobId={state.data.job.id}
            actions={isOtherAdmin(state.data.job.assignedAdminId, me?.id) ? [] : state.data.job.allowedActions}
            onChanged={refresh}
          />
          <section className="bot-card o07-tabs-card">
            <div className="o07-tabs" role="tablist" aria-label="테스트 및 검수">
              {managementTabs.map((tab) => (
                <button
                  key={tab.key}
                  id={`o07-tab-${tab.key}`}
                  ref={tab.key === 'inspection' ? inspectionTabRef : undefined}
                  type="button"
                  role="tab"
                  aria-selected={activeTab === tab.key}
                  aria-controls={`o07-panel-${tab.key}`}
                  tabIndex={activeTab === tab.key ? 0 : -1}
                  onClick={() => setActiveTab(tab.key)}
                  onKeyDown={(event) => {
                    if (!['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) return;
                    event.preventDefault();
                    const nextTab = event.key === 'Home' ? 'test'
                      : event.key === 'End' ? 'inspection'
                      : tab.key === 'test' ? 'inspection' : 'test';
                    setActiveTab(nextTab);
                    document.getElementById(`o07-tab-${nextTab}`)?.focus();
                  }}
                >
                  {tab.label}
                </button>
              ))}
            </div>
            <div id="o07-panel-test" className="o07-tab-panel" role="tabpanel"
              aria-labelledby="o07-tab-test" hidden={activeTab !== 'test'}>
              <TestRunSection
                job={state.data.job}
                runs={state.data.testRuns}
                onChanged={refresh}
              />
            </div>
            <div id="o07-panel-inspection" className="o07-tab-panel" role="tabpanel"
              aria-labelledby="o07-tab-inspection" hidden={activeTab !== 'inspection'}>
              <InspectionSection job={state.data.job} onChanged={refresh} />
            </div>
          </section>
        </>
      )}
    </section>
  );
}
