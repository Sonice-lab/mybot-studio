// O06 견적 등록 (F-QUO-001, API-03-03·12·13)
// 상태 문자열(job.status)은 비교하지 않고 displayStatus·allowedActions·담당 여부만 사용
// 스타일: features/production/quoteRegister.css (o06- 접두사)
import { useCallback, useState } from 'react';
import { generatePath, Link, useParams } from 'react-router';
import { useAuth } from '../../app/providers/useAuth';
import { paths } from '../../app/router/paths';
import { useLoad, type LoadState } from '../../shared/hooks/useLoad';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import {
  jobDetailApi,
  type AdminJobDetail,
  type CursorPage,
  type QuoteView,
} from '../../features/production/jobDetailApi';
import {
  CUSTOMER_MIN,
  OUTSIDE_EXACT,
  assigneeText,
  formatBytes,
  formatDateTime,
  hasAction,
  isOtherAdmin,
  kindLabel,
  showQuoteBlockedNotice,
  summarizeQuestions,
  textOrDash,
} from '../../features/production/jobDetailFormat';
import {
  QuoteExistingSection,
  QuoteHistorySection,
} from '../../features/production/QuoteExistingSection';
import { QuoteBlockedNotice } from '../../features/production/QuoteBlockedNotice';
import { QuoteRegisterForm } from '../../features/production/QuoteRegisterForm';
import '../../features/production/quoteRegister.css';

const LOAD_FAILED = '견적 등록 정보를 불러오지 못했습니다.';
const HISTORY_FAILED = '견적 이력을 불러오지 못했습니다.';
const NOT_FOUND = '제작 작업을 찾을 수 없습니다.';
const FORBIDDEN = '접근 권한이 없습니다.';
const BAD_ADDRESS = '올바르지 않은 작업 주소입니다.';

function QuoteRegisterView({ jobId }: { jobId: string }) {
  const { me } = useAuth();
  const loadJob = useCallback(() => jobDetailApi.get(jobId), [jobId]);
  const loadQuotes = useCallback(() => jobDetailApi.listQuotes(jobId), [jobId]);
  const job = useLoad(loadJob, LOAD_FAILED);
  const quotes = useLoad(loadQuotes, HISTORY_FAILED);
  const [registered, setRegistered] = useState<QuoteView | null>(null);

  const { refresh: refreshJob } = job;
  const { refresh: refreshQuotes } = quotes;
  const refreshAll = useCallback(() => {
    refreshJob();
    refreshQuotes();
  }, [refreshJob, refreshQuotes]);

  const state = job.state;

  return (
    <section className="o06-page">
      <p className="o06-links">
        <Link to={generatePath(paths.O03, { jobId })}>← 작업 상세</Link>
        <Link to={generatePath(paths.O05, { jobId })}>자료 검토</Link>
        {state.status === 'ready' && (
          <Link to={generatePath(paths.O04, { roomId: state.data.roomId })}>
            상담방
          </Link>
        )}
      </p>
      <header className="o06-header">
        <h1>견적 등록</h1>
      </header>

      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' &&
        (state.httpStatus === 404 || state.httpStatus === 400) && (
          <div className="state-view" role="alert">
            <p>{state.httpStatus === 404 ? NOT_FOUND : BAD_ADDRESS}</p>
            <Link className="button" to={paths.O02}>
              제작 목록으로
            </Link>
          </div>
        )}
      {state.status === 'error' && state.httpStatus === 403 && (
        <ErrorView message={FORBIDDEN} />
      )}
      {state.status === 'error' &&
        state.httpStatus !== 404 &&
        state.httpStatus !== 400 &&
        state.httpStatus !== 403 && (
          <ErrorView message={state.message} onRetry={job.reload} />
        )}

      {state.status === 'ready' && (
        <ReadyBody
          job={state.data}
          meId={me?.id}
          quotesState={quotes.state}
          registered={registered}
          onRegistered={(quote) => {
            setRegistered(quote);
            refreshAll();
          }}
          onRefresh={refreshAll}
          onRetryHistory={quotes.reload}
        />
      )}
    </section>
  );
}

function SubmissionSummary({ job }: { job: AdminJobDetail }) {
  const submission = job.latestSubmission;
  return (
    <section className="o06-card" aria-labelledby="o06-submission-title">
      <h2 id="o06-submission-title">검토 제출 자료</h2>
      {submission === null ? (
        <EmptyView message="아직 제출된 자료가 없습니다." />
      ) : (
        <SubmissionFacts submission={submission} />
      )}
    </section>
  );
}

function SubmissionFacts({
  submission,
}: {
  submission: NonNullable<AdminJobDetail['latestSubmission']>;
}) {
  const summary = summarizeQuestions(submission.testQuestions);
  return (
    <dl className="o06-facts">
      <div>
        <dt>제출 차수</dt>
        <dd>
          {submission.version}차 (#{submission.id})
        </dd>
      </div>
      <div>
        <dt>파일명</dt>
        <dd>{submission.fileName}</dd>
      </div>
      <div>
        <dt>쪽수 · 크기</dt>
        <dd>
          {submission.pageCount}쪽 · {formatBytes(submission.sizeBytes)}
        </dd>
      </div>
      <div>
        <dt>사이트명</dt>
        <dd>{textOrDash(submission.siteName)}</dd>
      </div>
      <div>
        <dt>제출 일시</dt>
        <dd>{formatDateTime(submission.createdAt)}</dd>
      </div>
      <div>
        <dt>테스트 질문</dt>
        <dd>
          고객 {summary.customerCount}개 (기대 페이지 {summary.customerWithPages}
          /{summary.customerCount}) · 범위 밖 {summary.outsideCount}개
        </dd>
      </div>
    </dl>
  );
}

function ReadyBody({
  job,
  meId,
  quotesState,
  registered,
  onRegistered,
  onRefresh,
  onRetryHistory,
}: {
  job: AdminJobDetail;
  meId: string | undefined;
  quotesState: LoadState<CursorPage<QuoteView>>;
  registered: QuoteView | null;
  onRegistered: (quote: QuoteView) => void;
  onRefresh: () => void;
  onRetryHistory: () => void;
}) {
  const other = isOtherAdmin(job.assignedAdminId, meId);
  const actions = other ? [] : job.allowedActions;
  const historyCount =
    quotesState.status === 'ready' ? quotesState.data.items.length : 0;
  const hasExisting =
    registered !== null || job.latestQuote !== null || historyCount > 0;
  const submission = job.latestSubmission;
  const canRegister =
    !other && hasAction(actions, 'REGISTER_QUOTE') && submission !== null;

  const summary = submission ? summarizeQuestions(submission.testQuestions) : null;
  const criteriaMet =
    summary !== null &&
    summary.customerCount >= CUSTOMER_MIN &&
    summary.customerWithPages === summary.customerCount &&
    summary.outsideCount === OUTSIDE_EXACT &&
    summary.outsideWithPages === 0;

  return (
    <>
      <dl className="o06-summary">
        <div>
          <dt>작업</dt>
          <dd>#{job.id}</dd>
        </div>
        <div>
          <dt>유형</dt>
          <dd>{kindLabel(job.kind)}</dd>
        </div>
        <div>
          <dt>상태</dt>
          <dd>
            <span className="o06-badge">{job.displayStatus}</span>
          </dd>
        </div>
        <div>
          <dt>담당 운영자</dt>
          <dd>{assigneeText(job.assignedAdminId, meId)}</dd>
        </div>
      </dl>

      {other && (
        <p className="o06-note" role="status">
          다른 운영자가 담당 중인 작업입니다. 조회만 가능합니다.
        </p>
      )}

      <SubmissionSummary job={job} />

      {hasExisting && (
        <QuoteExistingSection
          jobId={job.id}
          roomId={job.roomId}
          quote={registered ?? job.latestQuote}
          registered={registered !== null}
        />
      )}

      {!hasExisting && canRegister && submission && (
        <section className="o06-card">
          <QuoteRegisterForm
            jobId={job.id}
            submission={submission}
            unassigned={job.assignedAdminId === null}
            onRegistered={onRegistered}
            onConflict={onRefresh}
          />
        </section>
      )}

      {!hasExisting && !canRegister && !other && showQuoteBlockedNotice(actions) && (
        <section className="o06-card" aria-labelledby="o06-blocked-title">
          <h2 id="o06-blocked-title">견적을 등록할 수 없습니다</h2>
          <div className="o06-blocked-wrap">
            <QuoteBlockedNotice jobId={job.id} submission={submission} />
          </div>
          {(job.pendingOrder !== null || criteriaMet) && (
            <p className="o06-note">
              진행 중인 결제 주문 등 작업 조건으로 견적을 등록할 수 없습니다. 작업
              상세(O03)에서 상태를 확인해 주세요.
            </p>
          )}
        </section>
      )}

      {!hasExisting && !canRegister && !other && !showQuoteBlockedNotice(actions) && (
        <section className="o06-card" aria-labelledby="o06-unavailable-title">
          <h2 id="o06-unavailable-title">견적을 등록할 수 없습니다</h2>
          <p>
            현재 상태({job.displayStatus})에서는 견적을 등록할 수 없습니다. 자료
            제출 및 테스트 질문 검토를 마친 뒤 견적을 등록해 주세요.
          </p>
          <p className="o06-actions">
            <Link className="button" to={generatePath(paths.O03, { jobId: job.id })}>
              작업 상세
            </Link>
            <Link className="button" to={generatePath(paths.O05, { jobId: job.id })}>
              자료 검토
            </Link>
            <Link
              className="button"
              to={generatePath(paths.O04, { roomId: job.roomId })}
            >
              상담방
            </Link>
          </p>
        </section>
      )}

      {!hasExisting && other && (
        <p className="o06-actions">
          <Link className="button" to={generatePath(paths.O03, { jobId: job.id })}>
            작업 상세
          </Link>
          <Link
            className="button"
            to={generatePath(paths.O04, { roomId: job.roomId })}
          >
            상담방
          </Link>
        </p>
      )}

      <QuoteHistorySection state={quotesState} onRetry={onRetryHistory} />
    </>
  );
}

export function O06QuotePage() {
  const { jobId = '' } = useParams();
  // 다른 작업으로 이동하면 상태를 처음부터 다시 시작
  return <QuoteRegisterView key={jobId} jobId={jobId} />;
}
