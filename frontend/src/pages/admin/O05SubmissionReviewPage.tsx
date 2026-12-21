// O05 제출 자료 검토 (F-APP-004·F-APP-005·F-GEN-006, API-03-03·06·07·08·09)
// 상태 문자열(job.status)은 비교하지 않고 displayStatus·allowedActions만 사용
// 스타일: features/production/submissionReview.css (o05- 접두사)
import { useCallback, useState } from 'react';
import { generatePath, Link, useParams } from 'react-router';
import { useAuth } from '../../app/providers/useAuth';
import { paths } from '../../app/router/paths';
import { useLoad } from '../../shared/hooks/useLoad';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { TestQuestionEditor } from '../../features/knowledge/TestQuestionEditor';
import {
  jobDetailApi,
  type AdminJobDetail,
  type SubmissionView,
} from '../../features/production/jobDetailApi';
import {
  CUSTOMER_MIN,
  OUTSIDE_EXACT,
  assigneeText,
  hasAction,
  isOtherAdmin,
  showQuoteBlockedNotice,
  summarizeQuestions,
} from '../../features/production/jobDetailFormat';
import { ReadOnlyQuestionList } from '../../features/production/ReadOnlyQuestionList';
import { RevisionRequestForm } from '../../features/production/RevisionRequestForm';
import { SubmissionHistorySection } from '../../features/production/SubmissionHistorySection';
import { SubmissionDetailCard } from '../../features/production/SubmissionPdfButton';
import '../../features/chatbot/chatbot.css';
import '../../features/knowledge/knowledge.css';
import '../../features/production/submissionReview.css';

const LOAD_FAILED = '제출 자료 정보를 불러오지 못했습니다.';
const NOT_FOUND = '제작 작업을 찾을 수 없습니다.';
const FORBIDDEN = '접근 권한이 없습니다.';

function QuoteBlockedGuide({ submission }: { submission: SubmissionView | null }) {
  const summary = submission ? summarizeQuestions(submission.testQuestions) : null;
  return (
    <div className="o05-note" role="note">
      <p>
        견적 등록은 활성 고객 질문 {CUSTOMER_MIN}개 이상, 모든 활성 고객 질문의
        기대 페이지 설정, 활성 범위 밖 질문 정확히 {OUTSIDE_EXACT}개(기대 페이지
        없음)가 충족된 경우에만 가능합니다.
      </p>
      {summary && (
        <ul className="o05-plain-list">
          <li>
            활성 고객 질문 {summary.customerCount}개 (기준 {CUSTOMER_MIN}개 이상)
          </li>
          <li>
            기대 페이지 설정 {summary.customerWithPages}/{summary.customerCount}
          </li>
          <li>
            활성 범위 밖 질문 {summary.outsideCount}개 (기준 {OUTSIDE_EXACT}개,
            기대 페이지 설정 {summary.outsideWithPages}개)
          </li>
        </ul>
      )}
      <p className="o05-muted">
        질문 기준을 충족했는데도 견적 등록이 열리지 않으면 작업 상세(O03)에서
        기존 견적·결제 상태를 확인해 주세요.
      </p>
    </div>
  );
}

function ReviewView({ jobId }: { jobId: string }) {
  const { me } = useAuth();
  const load = useCallback(() => jobDetailApi.get(jobId), [jobId]);
  const { state, reload, refresh } = useLoad(load, LOAD_FAILED);
  const [revisionDone, setRevisionDone] = useState(false);

  return (
    <section className="bot-page kn-page o05-page">
      <p className="o05-links">
        <Link to={generatePath(paths.O03, { jobId })}>← 작업 상세</Link>
        {state.status === 'ready' && (
          <Link to={generatePath(paths.O04, { roomId: state.data.roomId })}>
            상담방
          </Link>
        )}
      </p>
      <header className="bot-page__header">
        <h1>제출 자료 검토</h1>
      </header>

      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && state.httpStatus === 404 && (
        <div className="state-view" role="alert">
          <p>{NOT_FOUND}</p>
          <Link className="button" to={paths.O02}>
            제작 목록으로
          </Link>
        </div>
      )}
      {state.status === 'error' && state.httpStatus === 403 && (
        <ErrorView message={state.message || FORBIDDEN} />
      )}
      {state.status === 'error' &&
        state.httpStatus !== 404 &&
        state.httpStatus !== 403 && (
          <ErrorView message={state.message} onRetry={reload} />
        )}

      {state.status === 'ready' && (
        <ReadyBody
          job={state.data}
          meId={me?.id}
          revisionDone={revisionDone}
          onRevisionSucceeded={() => {
            setRevisionDone(true);
            refresh();
          }}
          onRefresh={refresh}
        />
      )}
    </section>
  );
}

function ReadyBody({
  job,
  meId,
  revisionDone,
  onRevisionSucceeded,
  onRefresh,
}: {
  job: AdminJobDetail;
  meId: string | undefined;
  revisionDone: boolean;
  onRevisionSucceeded: () => void;
  onRefresh: () => void;
}) {
  const other = isOtherAdmin(job.assignedAdminId, meId);
  const actions = other ? [] : job.allowedActions;
  const canQuote = hasAction(actions, 'REGISTER_QUOTE');
  const canRevision = hasAction(actions, 'REQUEST_REVISION');

  return (
    <>
      <dl className="o05-summary">
        <div>
          <dt>작업</dt>
          <dd>#{job.id}</dd>
        </div>
        <div>
          <dt>상태</dt>
          <dd>
            <span className="o05-badge">{job.displayStatus}</span>
          </dd>
        </div>
        <div>
          <dt>담당 운영자</dt>
          <dd>{assigneeText(job.assignedAdminId, meId)}</dd>
        </div>
      </dl>

      {other && (
        <p className="o05-note" role="status">
          다른 운영자가 담당 중인 작업입니다. 조회만 가능합니다.
        </p>
      )}

      {revisionDone && (
        <p className="o05-success" role="status">
          고객에게 자료 보완을 요청했습니다.{' '}
          <Link to={generatePath(paths.O04, { roomId: job.roomId })}>
            상담방으로 이동
          </Link>
        </p>
      )}

      <SubmissionDetailCard submission={job.latestSubmission} />

      <article className="bot-card o05-card">
        <h2>테스트 질문</h2>
        {other ? (
          <ReadOnlyQuestionList submission={job.latestSubmission} />
        ) : (
          <>
            {job.latestSubmission && (
              <p className="bot-muted">
                제출 {job.latestSubmission.version}차 ·{' '}
                {job.latestSubmission.fileName} (
                {job.latestSubmission.pageCount}쪽) · 작업 상태:{' '}
                {job.displayStatus}
              </p>
            )}
            <TestQuestionEditor job={job} onSaved={onRefresh} />
          </>
        )}
      </article>

      {!other && (
        <section className="o05-card" aria-labelledby="o05-decision-title">
          <h2 id="o05-decision-title">검토 결정</h2>

          {canQuote && (
            <p>
              <Link
                className="button o05-primary"
                to={generatePath(paths.O06, { jobId: job.id })}
              >
                견적 등록
              </Link>
            </p>
          )}

          {showQuoteBlockedNotice(actions) && (
            <QuoteBlockedGuide submission={job.latestSubmission} />
          )}

          {canRevision && (
            <RevisionRequestForm
              jobId={job.id}
              onSucceeded={onRevisionSucceeded}
              onConflict={onRefresh}
            />
          )}

          {!canQuote && !canRevision && (
            <p>현재 상태에서 실행할 수 있는 검토 작업이 없습니다.</p>
          )}
        </section>
      )}

      <SubmissionHistorySection
        jobId={job.id}
        currentSubmissionId={job.latestSubmission?.id ?? null}
      />
    </>
  );
}

export function O05SubmissionReviewPage() {
  const { jobId = '' } = useParams();
  // 다른 작업으로 이동하면 상태를 처음부터 다시 시작
  return <ReviewView key={jobId} jobId={jobId} />;
}
