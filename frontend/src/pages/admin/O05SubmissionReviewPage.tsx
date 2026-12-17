// O05 제출 자료 검토 — 테스트 질문 영역 (#103, F-APP-004·F-GEN-006, API-03-08)
// 이 이슈에서는 테스트 질문 편집만 만듦. PDF 열람·보완 요청·견적 이동은 이 화면 담당자가 이어서 채움
import { useCallback } from 'react';
import { generatePath, Link, useParams } from 'react-router';
import { paths } from '../../app/router/paths';
import { useLoad } from '../../shared/hooks/useLoad';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { knowledgeApi } from '../../features/knowledge/knowledgeApi';
import { TestQuestionEditor } from '../../features/knowledge/TestQuestionEditor';
import '../../features/chatbot/chatbot.css';
import '../../features/knowledge/knowledge.css';

export function O05SubmissionReviewPage() {
  const { jobId = '' } = useParams();
  const load = useCallback(() => knowledgeApi.getJob(jobId), [jobId]);
  const { state, reload, refresh } = useLoad(
    load,
    '제출 자료 정보를 불러오지 못했습니다.',
  );

  return (
    <section className="bot-page kn-page">
      <p>
        <Link to={generatePath(paths.O03, { jobId })}>← 작업 상세</Link>
      </p>
      <header className="bot-page__header">
        <h1>제출 자료 검토</h1>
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
        <article className="bot-card">
          <h2>테스트 질문</h2>
          {state.data.latestSubmission && (
            <p className="bot-muted">
              제출 {state.data.latestSubmission.version}차 ·{' '}
              {state.data.latestSubmission.fileName} (
              {state.data.latestSubmission.pageCount}쪽) · 작업 상태:{' '}
              {state.data.displayStatus}
            </p>
          )}
          <TestQuestionEditor job={state.data} onSaved={refresh} />
        </article>
      )}
    </section>
  );
}
