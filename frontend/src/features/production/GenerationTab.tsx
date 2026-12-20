// O03 생성 탭: 생성 실행 이력(API-05-01 첫 페이지, 읽기 전용)
import { useCallback } from 'react';
import { generatePath, Link } from 'react-router';
import { paths } from '../../app/router/paths';
import { useLoad } from '../../shared/hooks/useLoad';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { knowledgeApi } from '../knowledge/knowledgeApi';
import {
  generationErrorLabel,
  runStatusLabel,
  runStatusTone,
} from '../knowledge/knowledgeFormat';
import { StatusTag } from '../knowledge/StatusTag';
import { formatDateTime } from './jobDetailFormat';

const LOAD_FAILED = '생성 이력을 불러오지 못했습니다.';

export function GenerationTab({ jobId }: { jobId: string }) {
  const load = useCallback(() => knowledgeApi.listGenerationRuns(jobId), [jobId]);
  const { state, reload } = useLoad(load, LOAD_FAILED);

  return (
    <div>
      <p>
        <Link
          className="button"
          to={generatePath(paths.O07, { jobId })}
        >
          생성·자동 테스트·검수(O07)로 이동
        </Link>
      </p>

      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView message={state.message} onRetry={reload} />
      )}
      {state.status === 'ready' && state.data.items.length === 0 && (
        <EmptyView message="아직 생성 이력이 없습니다." />
      )}
      {state.status === 'ready' && state.data.items.length > 0 && (
        <div className="o03-table-wrap">
          <table className="o03-table">
            <thead>
              <tr>
                <th scope="col">버전</th>
                <th scope="col">상태</th>
                <th scope="col">시작</th>
                <th scope="col">종료</th>
                <th scope="col">오류</th>
              </tr>
            </thead>
            <tbody>
              {state.data.items.map((run) => (
                <tr key={run.id}>
                  <td>#{run.versionId}</td>
                  <td>
                    <StatusTag tone={runStatusTone(run.status)}>
                      {runStatusLabel(run.status)}
                    </StatusTag>
                  </td>
                  <td>{formatDateTime(run.startedAt)}</td>
                  <td>{formatDateTime(run.finishedAt)}</td>
                  <td>{generationErrorLabel(run.errorCode)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
