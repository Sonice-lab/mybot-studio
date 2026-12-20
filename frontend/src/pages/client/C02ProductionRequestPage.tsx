// C02 제작 신청 (F-APP-001, API-03-01·02)
// 진행 중 여부는 원시 status가 아니라 서버가 준 displayStatus로 판단, 최종 중복 차단은 서버 409가 맡음
// 스타일: features/production/productionRequest.css (c02- 접두사)
import { useRef, useState, type ReactNode } from 'react';
import { generatePath, Link, useNavigate } from 'react-router';
import { paths } from '../../app/router/paths';
import { formatDateTime } from '../../features/production/jobDetailFormat';
import {
  applyProductionJob,
  listInitialJobs,
  type InitialJobView,
} from '../../features/production/productionRequestApi';
import {
  CONFLICT_NOT_FOUND_NOTICE,
  FINISHED_NOTICE,
  PRECAUTIONS,
  PROCESS_STEPS,
  findActiveInitialJob,
  hasFinishedInitialJob,
  toApplyFailure,
  toLoadFailure,
} from '../../features/production/productionRequestFormat';
import '../../features/production/productionRequest.css';
import { useLoad } from '../../shared/hooks/useLoad';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { SubmitButton } from '../../shared/ui/SubmitButton';

const LOAD_FALLBACK =
  '제작 신청 정보를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.';

interface Notice {
  kind: 'status' | 'alert';
  text: string;
  showHistoryLink?: boolean;
  recheck?: boolean;
}

function PageShell({ children }: { children: ReactNode }) {
  return (
    <section className="c02-page">
      <header className="c02-header">
        <h1>제작 신청</h1>
        <p className="c02-subtitle">
          맞춤 챗봇 제작 절차를 확인하고 1:1 제작 상담방을 개설할 수 있습니다.
        </p>
        <nav className="c02-nav" aria-label="바로가기">
          <Link className="button c02-link" to={paths.C01}>
            내 챗봇으로
          </Link>
          <Link className="button c02-link" to={paths.C03}>
            상담 내역
          </Link>
        </nav>
      </header>
      {children}
    </section>
  );
}

function ProcessGuide() {
  return (
    <>
      <section className="c02-card" aria-labelledby="c02-process-title">
        <h2 id="c02-process-title">제작 진행 절차</h2>
        <ol className="c02-steps">
          {PROCESS_STEPS.map((step, index) => (
            <li key={step.title} className="c02-step">
              <span className="c02-step-no" aria-hidden="true">
                {index + 1}
              </span>
              <span>
                <span className="c02-step-title">{step.title}</span>
                <span className="c02-step-detail">{step.detail}</span>
              </span>
            </li>
          ))}
        </ol>
      </section>
      <section className="c02-card" aria-labelledby="c02-caution-title">
        <h2 id="c02-caution-title">신청 전 확인 사항</h2>
        <ul className="c02-precautions">
          {PRECAUTIONS.map((text) => (
            <li key={text}>{text}</li>
          ))}
        </ul>
      </section>
    </>
  );
}

function ActiveJobCard({ job }: { job: InitialJobView }) {
  return (
    <section className="c02-card" aria-labelledby="c02-active-title">
      <h2 id="c02-active-title">진행 중인 제작 신청</h2>
      <p className="c02-active-text">
        이미 진행 중인 제작 신청이 있습니다. 워크스페이스당 최초 제작은 한
        번에 한 건만 진행할 수 있습니다.
      </p>
      <dl className="c02-summary">
        <dt>작업 번호</dt>
        <dd>#{job.id}</dd>
        <dt>현재 상태</dt>
        <dd>
          <span className="c02-badge">{job.displayStatus}</span>
        </dd>
        <dt>신청 일시</dt>
        <dd>{formatDateTime(job.createdAt)}</dd>
      </dl>
      <div className="c02-notice-actions">
        <Link
          className="button c02-primary c02-link"
          to={generatePath(paths.C04, { roomId: job.roomId })}
        >
          진행 중인 상담방으로 이동
        </Link>
        <Link className="button c02-link" to={paths.C03}>
          상담 내역 보기
        </Link>
        <Link className="button c02-link" to={paths.C01}>
          내 챗봇으로
        </Link>
      </div>
    </section>
  );
}

function ReadyView({
  jobs,
  onJobs,
}: {
  jobs: InitialJobView[];
  onJobs: (jobs: InitialJobView[]) => void;
}) {
  const navigate = useNavigate();
  const [pending, setPending] = useState(false);
  const [rechecking, setRechecking] = useState(false);
  const [notice, setNotice] = useState<Notice | null>(null);
  const inFlight = useRef(false);

  const active = findActiveInitialJob(jobs);

  // 신청 직후 서버 반영 여부를 목록으로 다시 확인
  const recheck = async (conflictText?: string) => {
    setRechecking(true);
    try {
      const next = await listInitialJobs();
      onJobs(next);
      if (findActiveInitialJob(next)) {
        setNotice(
          conflictText
            ? { kind: 'status', text: conflictText }
            : {
                kind: 'status',
                text: '이미 접수된 제작 신청을 확인했습니다. 기존 제작 상담방에서 이어서 진행해 주세요.',
              },
        );
      } else if (conflictText) {
        setNotice({
          kind: 'alert',
          text: CONFLICT_NOT_FOUND_NOTICE,
          showHistoryLink: true,
        });
      } else {
        setNotice({
          kind: 'status',
          text: '접수된 제작 신청이 아직 없습니다. 다시 상담하기를 눌러 주세요.',
        });
      }
    } catch {
      setNotice(
        conflictText
          ? { kind: 'alert', text: CONFLICT_NOT_FOUND_NOTICE, showHistoryLink: true }
          : {
              kind: 'alert',
              text: '진행 상태를 확인하지 못했습니다. 잠시 후 다시 시도해 주세요.',
              recheck: true,
            },
      );
    } finally {
      setRechecking(false);
    }
  };

  const apply = async () => {
    if (inFlight.current) return;
    inFlight.current = true;
    setPending(true);
    setNotice(null);
    try {
      const job = await applyProductionJob();
      navigate(generatePath(paths.C04, { roomId: job.roomId }), {
        replace: true,
      });
      return;
    } catch (error) {
      const failure = toApplyFailure(error);
      inFlight.current = false;
      setPending(false);
      if (failure.conflict && failure.message) {
        await recheck(failure.message);
      } else if (failure.message) {
        setNotice({
          kind: 'alert',
          text: failure.message,
          recheck: failure.recheck,
        });
      }
    }
  };

  return (
    <>
      {notice && (
        <div
          className={`c02-notice c02-notice--${notice.kind}`}
          role={notice.kind === 'alert' ? 'alert' : 'status'}
        >
          <p>{notice.text}</p>
          {(notice.showHistoryLink || notice.recheck) && (
            <div className="c02-notice-actions">
              {notice.recheck && (
                <button
                  type="button"
                  className="button"
                  disabled={rechecking}
                  onClick={() => void recheck()}
                >
                  {rechecking ? '확인 중…' : '진행 상태 다시 확인'}
                </button>
              )}
              {notice.showHistoryLink && (
                <Link className="button c02-link" to={paths.C03}>
                  상담 내역 보기
                </Link>
              )}
            </div>
          )}
        </div>
      )}

      {active ? (
        <ActiveJobCard job={active} />
      ) : null}

      <ProcessGuide />

      {!active && (
        <section className="c02-card" aria-label="제작 신청">
          <div className="c02-action">
            {hasFinishedInitialJob(jobs) && (
              <p className="c02-previous" role="status">
                {FINISHED_NOTICE}
              </p>
            )}
            <p className="c02-action-note">
              상담하기를 누르면 제작 신청이 접수되고 1:1 제작 상담방으로
              이동합니다.
            </p>
            <SubmitButton
              type="button"
              className="button c02-primary"
              pending={pending}
              pendingText="상담방 여는 중…"
              disabled={rechecking}
              onClick={() => void apply()}
            >
              상담하기
            </SubmitButton>
          </div>
        </section>
      )}
    </>
  );
}

export function C02ProductionRequestPage() {
  const { state, reload, update } = useLoad(listInitialJobs, LOAD_FALLBACK);

  if (state.status === 'loading') {
    return (
      <PageShell>
        <LoadingView message="제작 신청 정보를 불러오는 중입니다…" />
      </PageShell>
    );
  }
  if (state.status === 'error') {
    const failure = toLoadFailure(state.httpStatus);
    return (
      <PageShell>
        <ErrorView
          message={failure.message}
          onRetry={failure.retry ? reload : undefined}
        />
      </PageShell>
    );
  }
  return (
    <PageShell>
      <ReadyView jobs={state.data} onJobs={update} />
    </PageShell>
  );
}
