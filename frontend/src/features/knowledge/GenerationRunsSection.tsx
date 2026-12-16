// O07 생성 이력 + "다시 생성" (API-05-01·05-02)
// 이력은 지우지 않고 쌓임 (실패한 시도도 남음). 다시 생성은 같은 설정으로 새 자료 버전을 만듦
import { useState } from 'react';
import { ApiError } from '../../shared/api/ApiError';
import { EmptyView } from '../../shared/ui/EmptyView';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { formatDateTime } from '../token/ledgerFormat';
import { knowledgeApi } from './knowledgeApi';
import {
  canRetryGeneration,
  generationErrorLabel,
  runStatusLabel,
  runStatusTone,
} from './knowledgeFormat';
import { StatusTag } from './StatusTag';
import type { GenerationRun, JobDetail } from './types';

interface Props {
  job: JobDetail;
  runs: GenerationRun[];
  onChanged: () => void; // 요청 뒤 화면을 다시 불러옴
}

export function GenerationRunsSection({ job, runs, onChanged }: Props) {
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const retry = async () => {
    setPending(true);
    setError(null);
    try {
      await knowledgeApi.retryGeneration(job.id);
    } catch (e) {
      // 409: 담당이 아니거나 이미 다른 상태 → 서버 문구를 보여 주고 최신 상태로 다시 불러옴
      setError(
        e instanceof ApiError
          ? e.message
          : '다시 생성을 시작하지 못했습니다. 잠시 후 다시 시도해 주세요.',
      );
    } finally {
      setPending(false);
      onChanged();
    }
  };

  return (
    <article className="bot-card">
      <h2>생성 이력</h2>
      {job.status === 'GENERATION_FAILED' && (
        <p className="bot-error" role="status">
          자료 생성에 실패했습니다. 원인을 확인한 뒤 다시 생성해 주세요.
        </p>
      )}

      {runs.length === 0 ? (
        <EmptyView message="아직 생성 이력이 없습니다." />
      ) : (
        <div className="kn-table-wrap">
          <table className="kn-table">
            <caption className="kn-sr-only">자료 생성 이력</caption>
            <thead>
              <tr>
                <th scope="col">자료 버전</th>
                <th scope="col">상태</th>
                <th scope="col">시작</th>
                <th scope="col">종료</th>
                <th scope="col">오류</th>
              </tr>
            </thead>
            <tbody>
              {runs.map((run) => (
                <tr key={run.id}>
                  <td>#{run.versionId}</td>
                  <td>
                    <StatusTag tone={runStatusTone(run.status)}>
                      {runStatusLabel(run.status)}
                    </StatusTag>
                  </td>
                  <td>{run.startedAt ? formatDateTime(run.startedAt) : '-'}</td>
                  <td>
                    {run.finishedAt ? formatDateTime(run.finishedAt) : '-'}
                  </td>
                  <td>{generationErrorLabel(run.errorCode)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {canRetryGeneration(job) && (
        <p>
          <SubmitButton
            type="button"
            pending={pending}
            pendingText="요청 중…"
            className="button button--primary"
            onClick={() => void retry()}
          >
            다시 생성
          </SubmitButton>{' '}
          <span className="bot-muted">
            같은 설정으로 자료를 처음부터 다시 만들고, 끝나면 자동 테스트를 다시
            합니다.
          </span>
        </p>
      )}
      {error && (
        <p className="bot-error" role="alert">
          {error}
        </p>
      )}
    </article>
  );
}
