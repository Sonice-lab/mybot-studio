// O03 제작 작업 상세 (F-APP-007, API-03-03·04·06·09·13 외)
// 상태 문자열(job.status)은 화면에서 비교하지 않고 displayStatus·allowedActions만 사용
// 스타일: features/production/jobDetail.css (o03- 접두사)
import { useCallback, useEffect, useRef, useState } from 'react';
import { generatePath, Link, useParams } from 'react-router';
import { useAuth } from '../../app/providers/useAuth';
import { paths } from '../../app/router/paths';
import { ImpossiblePanel } from '../../features/production/ImpossiblePanel';
import { JobSummary } from '../../features/production/JobSummary';
import { JobTabs } from '../../features/production/JobTabs';
import { jobDetailApi } from '../../features/production/jobDetailApi';
import {
  isOtherAdmin,
  type TabKey,
} from '../../features/production/jobDetailFormat';
import '../../features/production/jobDetail.css';
import '../../features/chatbot/chatbot.css';
import { useLoad } from '../../shared/hooks/useLoad';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';

const LOAD_FAILED = '제작 작업을 불러오지 못했습니다.';
const NOT_FOUND = '제작 작업을 찾을 수 없습니다.';
const FORBIDDEN = '접근 권한이 없습니다.';

interface ModalControls {
  tab: TabKey;
  onTabChange: (tab: TabKey) => void;
  onClose: () => void;
}

function JobDetailView({
  jobId,
  modal,
}: {
  jobId: string;
  modal?: ModalControls;
}) {
  const { me } = useAuth();
  const load = useCallback(() => jobDetailApi.get(jobId), [jobId]);
  const { state, reload, refresh } = useLoad(load, LOAD_FAILED);
  const [scrolled, setScrolled] = useState(false);

  return (
    <section className="o03-page">
      <header
        className="o03-header"
        data-scrolled={modal ? scrolled : undefined}
      >
        <h1 id={modal ? 'o03-dialog-title' : undefined}>제작 작업 상세</h1>
        <div className="o03-header-actions">
          {!modal && (
            <Link className="button" to={paths.O02}>
              제작 목록
            </Link>
          )}
          {state.status === 'ready' && (
            <Link
              className={modal ? 'button' : 'button o03-primary'}
              to={generatePath(paths.O04, { roomId: state.data.roomId })}
            >
              상담방으로 이동
            </Link>
          )}
          {modal && (
            <button type="button" className="button" onClick={modal.onClose}>
              닫기
            </button>
          )}
        </div>
      </header>

      <div
        className="o03-detail-body"
        onScroll={
          modal
            ? (event) => setScrolled(event.currentTarget.scrollTop > 0)
            : undefined
        }
      >
        {state.status === 'loading' && <LoadingView />}

        {state.status === 'error' && state.httpStatus === 404 && (
          <div className="state-view" role="alert">
            <p>{NOT_FOUND}</p>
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
          <ReadyView
            job={state.data}
            meId={me?.id}
            modal={modal}
            onChanged={refresh}
          />
        )}
      </div>
    </section>
  );
}

function ReadyView({
  job,
  meId,
  modal,
  onChanged,
}: {
  job: Awaited<ReturnType<typeof jobDetailApi.get>>;
  meId: string | undefined;
  modal?: ModalControls;
  onChanged: () => void; // 판정·철회 뒤 작업 상세를 조용히 다시 불러옴 (안내 문구가 사라지지 않게)
}) {
  const other = isOtherAdmin(job.assignedAdminId, meId);
  // 비담당 운영자는 조회만 가능: 서버 값과 관계없이 실행 버튼을 모두 숨김
  const actions = other ? [] : job.allowedActions;

  return (
    <>
      {other && (
        <p className="o03-note" role="status">
          다른 운영자가 담당 중인 작업입니다. 조회만 가능합니다.
        </p>
      )}
      <JobSummary job={job} meId={meId} />
      <ImpossiblePanel jobId={job.id} actions={actions} onChanged={onChanged} />
      <JobTabs
        job={job}
        actions={actions}
        modalTab={modal?.tab}
        onModalTabChange={modal?.onTabChange}
      />
    </>
  );
}

export function JobDetailModal({
  jobId,
  onClose,
}: {
  jobId: string;
  onClose: () => void;
}) {
  const dialogRef = useRef<HTMLDialogElement>(null);
  const [tab, setTab] = useState<TabKey>('materials');

  useEffect(() => {
    const dialog = dialogRef.current;
    dialog?.showModal();
    return () => {
      if (dialog?.open) dialog.close();
    };
  }, []);

  return (
    <dialog
      ref={dialogRef}
      className="o03-dialog"
      aria-labelledby="o03-dialog-title"
      onCancel={(event) => {
        event.preventDefault();
        onClose();
      }}
    >
      <JobDetailView
        jobId={jobId}
        modal={{ tab, onTabChange: setTab, onClose }}
      />
      <footer className="o03-dialog-footer">
        <Link
          className="button o03-primary"
          to={{
            pathname: generatePath(paths.O03, { jobId }),
            search: new URLSearchParams({ tab }).toString(),
          }}
        >
          크게 보기
        </Link>
      </footer>
    </dialog>
  );
}

export function O03JobDetailPage() {
  const { jobId = '' } = useParams();
  // 다른 작업으로 이동하면 상태를 처음부터 다시 시작
  return <JobDetailView key={jobId} jobId={jobId} />;
}
