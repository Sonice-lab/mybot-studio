// C05 자료 제출·재제출 (F-APP-003·005, API-03-03·05)
// 제출 가능 여부는 상태 문자열이 아니라 서버가 준 allowedActions의 SUBMIT_MATERIALS만 보고 판단
// 스타일: features/production/submission.css (c05- 접두사)
import { useCallback, useState, type ReactNode } from 'react';
import { generatePath, Link, useLocation, useParams } from 'react-router';
import { paths } from '../../app/router/paths';
import { SubmissionForm } from '../../features/production/SubmissionForm';
import {
  submissionApi,
  type SubmissionJob,
} from '../../features/production/submissionApi';
import '../../features/production/submission.css';
import { getAllWorkEvents } from '../../features/support/workCardApi';
import { getWorkMessageAction } from '../../features/support/workCardFormat';
import { useLoad } from '../../shared/hooks/useLoad';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';

const STATE_CHANGED = '현재 작업 상태가 바뀌어 제출할 수 없습니다.';
const STATE_RELOADED = `${STATE_CHANGED} 최신 상태를 불러왔습니다.`;
const STATE_RELOAD_FAILED = `${STATE_CHANGED} 최신 상태를 불러오지 못했습니다. 잠시 후 화면을 새로고침해 주세요.`;

function PageHeader({
  title,
  backTo,
  backLabel,
}: {
  title: string;
  backTo: string;
  backLabel: string;
}) {
  return (
    <header className="c05-header">
      <h1>{title}</h1>
      <Link className="button c05-back" to={backTo}>
        {backLabel}
      </Link>
    </header>
  );
}

function PageShell({ children }: { children: ReactNode }) {
  return <section className="c05-page">{children}</section>;
}

function SubmissionView({
  job,
  entryAllowed,
  reason,
  notice,
  onInvalidState,
}: {
  job: SubmissionJob;
  entryAllowed: boolean;
  reason: string | null;
  notice: string | null;
  onInvalidState: () => void;
}) {
  const canSubmit = entryAllowed && job.allowedActions.includes('SUBMIT_MATERIALS');
  // 보완 요청에 따른 재제출일 때만 "재제출" 제목
  const revision = canSubmit && job.status === 'REVISION_REQUIRED';
  const backTo = generatePath(paths.C04, { roomId: job.roomId });

  return (
    <PageShell>
      <PageHeader
        title={revision ? '자료 재제출' : '자료 제출'}
        backTo={backTo}
        backLabel="상담방으로 이동"
      />

      <dl className="c05-status">
        <div>
          <dt>작업</dt>
          <dd>#{job.id}</dd>
        </div>
        <div>
          <dt>상태</dt>
          <dd><span className="c05-badge">{job.displayStatus}</span></dd>
        </div>
      </dl>

      {notice && (
        <p className="c05-notice" role="status">
          {notice}
        </p>
      )}

      {canSubmit ? (
        <>
          {revision && reason && <p className="c05-note">보완 사유: {reason}</p>}
          <SubmissionForm
            key={job.latestSubmission?.id ?? 'first'}
            job={job}
            onInvalidState={onInvalidState}
          />
        </>
      ) : (
        <p className="c05-note c05-unavailable" role="status">
          현재 상담방의 제출 또는 보완 요청 카드에서 자료 제출을 진행해 주세요.
        </p>
      )}
    </PageShell>
  );
}

export function C05SubmissionPage() {
  const { jobId = '' } = useParams();
  const { state: entry } = useLocation();
  const eventId = typeof entry?.submissionEventId === 'string' ? entry.submissionEventId : null;
  const roomId = typeof entry?.roomId === 'string' ? entry.roomId : null;
  const entryBackTo = roomId && /^[1-9]\d*$/.test(roomId)
    ? generatePath(paths.C04, { roomId })
    : paths.C03;
  const entryBackLabel = entryBackTo === paths.C03 ? '상담 내역으로 이동' : '상담방으로 이동';
  const load = useCallback(async () => {
    const job = await submissionApi.getJob(jobId);
    if (!eventId || roomId !== job.roomId || !job.allowedActions.includes('SUBMIT_MATERIALS')) {
      return { job, entryAllowed: false, reason: null };
    }
    const events = await getAllWorkEvents(job.roomId);
    const event = events.find((item) => item.id === eventId && item.jobId === job.id &&
      (item.type === 'SUBMISSION_REQUESTED' || item.type === 'REVISION_REQUESTED'));
    const action = event && getWorkMessageAction(event, events, job, {
      quotes: {}, payments: {}, submissions: {}, failed: false,
    });
    return { job, entryAllowed: action?.available === true, reason: event?.reason ?? null };
  }, [jobId, eventId, roomId]);
  const { state, reload, update } = useLoad(
    load,
    '작업 정보를 불러오지 못했습니다.',
  );
  const [notice, setNotice] = useState<string | null>(null);

  // 409: 작업 상태가 바뀜. 최신 작업을 다시 읽고, 폼이 사라져도 안내가 남도록 여기서 보관
  const handleInvalidState = () => {
    setNotice(`${STATE_CHANGED} 최신 상태를 확인하는 중입니다.`);
    submissionApi.getJob(jobId).then(
      (job) => {
        update({ job, entryAllowed: false, reason: null });
        setNotice(STATE_RELOADED);
      },
      () => setNotice(STATE_RELOAD_FAILED),
    );
  };

  if (state.status === 'loading') {
    return (
      <PageShell>
        <PageHeader
          title="자료 제출"
          backTo={entryBackTo}
          backLabel={entryBackLabel}
        />
        <LoadingView />
      </PageShell>
    );
  }

  if (state.status === 'error') {
    const notFound = state.httpStatus === 404;
    return (
      <PageShell>
        <PageHeader
          title="자료 제출"
          backTo={entryBackTo}
          backLabel={entryBackLabel}
        />
        <ErrorView
          message={notFound ? '작업을 찾을 수 없습니다.' : state.message}
          onRetry={notFound ? undefined : reload}
        />
      </PageShell>
    );
  }

  return (
    <SubmissionView
      job={state.data.job}
      entryAllowed={state.data.entryAllowed}
      reason={state.data.reason}
      notice={notice}
      onInvalidState={handleInvalidState}
    />
  );
}
