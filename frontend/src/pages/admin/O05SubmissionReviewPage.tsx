// O05 제출 자료 검토 (F-APP-004·F-APP-005·F-GEN-006, API-03-03·06·07·08·09)
// 상태 문자열(job.status)은 비교하지 않고 displayStatus·allowedActions만 사용
// 스타일: features/production/submissionReview.css (o05- 접두사)
import { useCallback, useRef, useState } from 'react';
import { generatePath, Link, useNavigate, useParams, useSearchParams } from 'react-router';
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
import { RevisionRequestForm } from '../../features/production/RevisionRequestForm';
import { ReviewConfirmDialog } from '../../features/production/ReviewConfirmDialog';
import { SubmissionHistorySection } from '../../features/production/SubmissionHistorySection';
import { SubmissionDetailCard } from '../../features/production/SubmissionPdfButton';
import '../../features/chatbot/chatbot.css';
import '../../features/knowledge/knowledge.css';
import '../../features/production/jobDetail.css';
import '../../features/production/submissionReview.css';

const LOAD_FAILED = '제출 자료 정보를 불러오지 못했습니다.';
const NOT_FOUND = '제작 작업을 찾을 수 없습니다.';
const FORBIDDEN = '접근 권한이 없습니다.';
const reviewTabs = [
  { key: 'questions', label: '테스트 질문' },
  { key: 'decision', label: '검토 결정' },
  { key: 'history', label: '제출 이력' },
] as const;

function QuoteBlockedGuide({ submission }: { submission: SubmissionView | null }) {
  const summary = submission ? summarizeQuestions(submission.testQuestions) : null;
  return (
    <div className="o05-note" role="note">
      <p>
        견적 등록은 활성 고객 질문 {CUSTOMER_MIN}개 이상, 모든 활성 고객 질문의
        기대 페이지 설정, 활성 범위 외 질문 정확히 {OUTSIDE_EXACT}개(기대 페이지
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
            활성 범위 외 질문 {summary.outsideCount}개 (기준 {OUTSIDE_EXACT}개,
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
  const navigate = useNavigate();
  const load = useCallback(() => jobDetailApi.get(jobId), [jobId]);
  const { state, reload, refresh } = useLoad(load, LOAD_FAILED);
  const [conflict, setConflict] = useState<string | null>(null);

  return (
    <section className="bot-page kn-page o05-page">
      <header className="o05-header">
        <h1>제출 자료 검토</h1>
        <div className="o05-links">
          {state.status === 'ready' && (
            <Link className="button button--primary" to={generatePath(paths.O04, { roomId: state.data.roomId })}>
              상담방으로 이동
            </Link>
          )}
          <Link className="button" to={generatePath(paths.O03, { jobId })}>
            작업 상세
          </Link>
        </div>
      </header>

      {conflict && <p className="o05-error" role="alert">{conflict}</p>}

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
          onRevisionSucceeded={() => {
            void navigate(generatePath(paths.O04, { roomId: state.data.roomId }));
          }}
          onRefresh={refresh}
          onConflict={(message) => {
            setConflict(message);
            reload();
          }}
        />
      )}
    </section>
  );
}

function ReadyBody({
  job,
  meId,
  onRevisionSucceeded,
  onRefresh,
  onConflict,
}: {
  job: AdminJobDetail;
  meId: string | undefined;
  onRevisionSucceeded: () => void;
  onRefresh: () => void;
  onConflict: (message: string) => void;
}) {
  const other = isOtherAdmin(job.assignedAdminId, meId);
  const actions = other ? [] : job.allowedActions;
  const canQuote = hasAction(actions, 'REGISTER_QUOTE');
  const canRevision = hasAction(actions, 'REQUEST_REVISION');
  const navigate = useNavigate();
  const quoteDialog = useRef<HTMLDialogElement>(null);
  const quoteAction = canQuote && (
    <button
      type="button"
      className="button button--primary"
      onClick={() => quoteDialog.current?.showModal()}
    >
      자료 승인
    </button>
  );
  const [params, setParams] = useSearchParams();
  const activeTab = reviewTabs.find((tab) => tab.key === params.get('tab'))?.key ?? 'questions';

  const selectTab = (key: (typeof reviewTabs)[number]['key']) => {
    const next = new URLSearchParams(params);
    next.set('tab', key);
    setParams(next, { replace: true });
  };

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

      <SubmissionDetailCard key={activeTab} submission={job.latestSubmission} />

      <section className="o05-card o05-tabs-card">
        <div className="o05-tabs" role="tablist" aria-label="제출 자료 검토 탭">
          {reviewTabs.map((tab, index) => (
            <button
              key={tab.key}
              type="button"
              role="tab"
              id={`o05-tab-${tab.key}`}
              aria-selected={activeTab === tab.key}
              aria-controls={`o05-panel-${tab.key}`}
              tabIndex={activeTab === tab.key ? 0 : -1}
              onClick={() => selectTab(tab.key)}
              onKeyDown={(event) => {
                if (event.key !== 'ArrowRight' && event.key !== 'ArrowLeft') return;
                event.preventDefault();
                const nextIndex = (index + (event.key === 'ArrowRight' ? 1 : -1) + reviewTabs.length) % reviewTabs.length;
                const nextTab = reviewTabs[nextIndex].key;
                selectTab(nextTab);
                document.getElementById(`o05-tab-${nextTab}`)?.focus();
              }}
            >
              {tab.label}
            </button>
          ))}
        </div>
        <div
          className="o05-tab-panel"
          role="tabpanel"
          id="o05-panel-questions"
          aria-labelledby="o05-tab-questions"
          hidden={activeTab !== 'questions'}
        >
          <TestQuestionEditor
            job={job}
            onSaved={onRefresh}
            readOnly={other}
            header={job.latestSubmission && (
              <p className="o05-question-submission">
                <span>제출 v{job.latestSubmission.version}</span>
                <span aria-hidden="true" className="o05-submission-separator">·</span>
                <span>{job.latestSubmission.fileName} (총 {job.latestSubmission.pageCount} 페이지)</span>
                <span aria-hidden="true" className="o05-submission-separator">·</span>
                <span>작업 상태 : {job.displayStatus}</span>
              </p>
            )}
          />
        </div>

        <div
          className="o05-tab-panel"
          role="tabpanel"
          id="o05-panel-decision"
          aria-labelledby="o05-tab-decision"
          hidden={activeTab !== 'decision'}
        >
          {showQuoteBlockedNotice(actions) && (
            <QuoteBlockedGuide submission={job.latestSubmission} />
          )}

          {canRevision && (
            <RevisionRequestForm
              jobId={job.id}
              onSucceeded={onRevisionSucceeded}
              onConflict={onConflict}
              quoteAction={quoteAction}
            />
          )}

          {!canRevision && canQuote && (
            <div className="o05-decision-actions">{quoteAction}</div>
          )}

          {canQuote && (
            <ReviewConfirmDialog
              dialog={quoteDialog}
              title="자료를 승인하시겠습니까?"
              message={'확인하면 견적 등록 화면으로 이동합니다.\n해당 화면에서 견적 금액과 산정 사유를 입력할 수 있습니다.'}
              confirmLabel="자료 승인"
              onConfirm={() => void navigate(generatePath(paths.O06, { jobId: job.id }))}
            />
          )}

          {!canQuote && !canRevision && (
            <p className="o05-decision-empty">현재 상태에서 실행할 수 있는 검토 작업이 없습니다.</p>
          )}
        </div>

        <div
          className="o05-tab-panel"
          role="tabpanel"
          id="o05-panel-history"
          aria-labelledby="o05-tab-history"
          hidden={activeTab !== 'history'}
        >
          <SubmissionHistorySection
            jobId={job.id}
            currentSubmissionId={job.latestSubmission?.id ?? null}
            active={activeTab === 'history'}
          />
        </div>
      </section>
    </>
  );
}

export function O05SubmissionReviewPage() {
  const { jobId = '' } = useParams();
  // 다른 작업으로 이동하면 상태를 처음부터 다시 시작
  return <ReviewView key={jobId} jobId={jobId} />;
}
