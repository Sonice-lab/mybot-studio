// O03 제작 작업 상세 (F-APP-007, API-03-03·04·06·09·13 외)
// 상태 문자열(job.status)은 화면에서 비교하지 않고 displayStatus·allowedActions만 사용
// 스타일: features/production/jobDetail.css (o03- 접두사)
import { useCallback, useState } from 'react';
import { Link, useParams } from 'react-router';
import { useAuth } from '../../app/providers/useAuth';
import { paths } from '../../app/router/paths';
import { JobActionPanel } from '../../features/production/JobActionPanel';
import { JobSummary } from '../../features/production/JobSummary';
import { JobTabs } from '../../features/production/JobTabs';
import { jobDetailApi } from '../../features/production/jobDetailApi';
import { isOtherAdmin } from '../../features/production/jobDetailFormat';
import '../../features/production/jobDetail.css';
import '../../features/chatbot/chatbot.css';
import { useLoad } from '../../shared/hooks/useLoad';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';

const LOAD_FAILED = '제작 작업을 불러오지 못했습니다.';
const NOT_FOUND = '제작 작업을 찾을 수 없습니다.';
const FORBIDDEN = '접근 권한이 없습니다.';

function JobDetailView({ jobId }: { jobId: string }) {
  const { me } = useAuth();
  const load = useCallback(() => jobDetailApi.get(jobId), [jobId]);
  const { state, reload, refresh } = useLoad(load, LOAD_FAILED);
  const [historyVersion, setHistoryVersion] = useState(0);

  const onChanged = () => {
    refresh();
    setHistoryVersion((value) => value + 1);
  };

  return (
    <section className="o03-page">
      <header className="o03-header">
        <h1>제작 작업 상세</h1>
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
        <ReadyView
          job={state.data}
          meId={me?.id}
          historyVersion={historyVersion}
          onChanged={onChanged}
        />
      )}
    </section>
  );
}

function ReadyView({
  job,
  meId,
  historyVersion,
  onChanged,
}: {
  job: Awaited<ReturnType<typeof jobDetailApi.get>>;
  meId: string | undefined;
  historyVersion: number;
  onChanged: () => void;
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
      {!other && (
        <JobActionPanel job={job} actions={actions} onChanged={onChanged} />
      )}
      <JobTabs job={job} actions={actions} historyVersion={historyVersion} />
    </>
  );
}

export function O03JobDetailPage() {
  const { jobId = '' } = useParams();
  // 다른 작업으로 이동하면 상태를 처음부터 다시 시작
  return <JobDetailView key={jobId} jobId={jobId} />;
}
