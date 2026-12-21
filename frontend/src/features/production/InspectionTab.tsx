// O03 검수 탭: 최신 자동 테스트 3기준 요약과 이력(API-05-03 첫 페이지, 읽기 전용). 상세는 O07
import { useCallback } from 'react';
import { generatePath, Link } from 'react-router';
import { paths } from '../../app/router/paths';
import { useLoad } from '../../shared/hooks/useLoad';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { knowledgeApi } from '../knowledge/knowledgeApi';
import {
  EXTRACTION_FAIL_MAX,
  SEARCH_PASS_MIN,
  percent,
  runStatusLabel,
  runStatusTone,
} from '../knowledge/knowledgeFormat';
import { StatusTag } from '../knowledge/StatusTag';
import type { TestRun } from '../knowledge/types';
import { formatDateTime } from './jobDetailFormat';

const LOAD_FAILED = '자동 테스트 이력을 불러오지 못했습니다.';

// 종합 판정: 실행 실패 / 품질 미통과 / 통과 (끝나지 않은 실행은 상태 문구)
function verdict(run: TestRun): {
  label: string;
  tone: 'on' | 'off' | 'warn';
} {
  if (run.status === 'FAILED') return { label: '실행 실패', tone: 'warn' };
  if (run.passed === true) return { label: '통과', tone: 'on' };
  if (run.passed === false) return { label: '품질 미통과', tone: 'warn' };
  return { label: runStatusLabel(run.status), tone: runStatusTone(run.status) };
}

function outsideText(value: boolean | null): string {
  if (value === null) return '-';
  return value ? '2/2 통과' : '미통과';
}

function CriteriaSummary({ run }: { run: TestRun }) {
  const result = verdict(run);
  return (
    <>
      <h3>최신 자동 테스트</h3>
      <p>
        <StatusTag tone={result.tone}>{result.label}</StatusTag>{' '}
        <span className="o03-muted">
          버전 #{run.versionId} · {formatDateTime(run.createdAt)}
        </span>
      </p>
      <dl className="o03-facts">
        <div>
          <dt>고객 질문 검색 통과율</dt>
          <dd>
            {percent(run.searchPassRate)}{' '}
            <span className="o03-muted">
              (기준 {percent(SEARCH_PASS_MIN)} 이상)
            </span>
          </dd>
        </div>
        <div>
          <dt>범위 밖 질문</dt>
          <dd>
            {outsideText(run.outOfScopePassed)}{' '}
            <span className="o03-muted">(기준 2/2)</span>
          </dd>
        </div>
        <div>
          <dt>추출 실패율</dt>
          <dd>
            {percent(run.extractionFailureRate)}{' '}
            <span className="o03-muted">
              (기준 {percent(EXTRACTION_FAIL_MAX)} 이하)
            </span>
          </dd>
        </div>
      </dl>
    </>
  );
}

export function InspectionTab({ jobId }: { jobId: string }) {
  const load = useCallback(() => knowledgeApi.listTestRuns(jobId), [jobId]);
  const { state, reload } = useLoad(load, LOAD_FAILED);
  const runs = state.status === 'ready' ? state.data.items : [];

  return (
    <div>
      <p>
        실제 검수 채팅, 최종 승인, 재테스트는 생성·자동 테스트·검수 화면에서
        진행합니다.
      </p>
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
      {state.status === 'ready' && runs.length === 0 && (
        <EmptyView message="아직 자동 테스트·검수 이력이 없습니다." />
      )}
      {runs.length > 0 && (
        <>
          <CriteriaSummary run={runs[0]} />
          <h3>자동 테스트 이력</h3>
          <div className="o03-table-wrap">
            <table className="o03-table">
              <thead>
                <tr>
                  <th scope="col">버전</th>
                  <th scope="col">상태</th>
                  <th scope="col">종합 판정</th>
                  <th scope="col">검색 통과율</th>
                  <th scope="col">범위 밖</th>
                  <th scope="col">추출 실패율</th>
                  <th scope="col">실행일시</th>
                </tr>
              </thead>
              <tbody>
                {runs.map((run) => {
                  const result = verdict(run);
                  return (
                    <tr key={run.id}>
                      <td>#{run.versionId}</td>
                      <td>{runStatusLabel(run.status)}</td>
                      <td>
                        <StatusTag tone={result.tone}>{result.label}</StatusTag>
                      </td>
                      <td>{percent(run.searchPassRate)}</td>
                      <td>{outsideText(run.outOfScopePassed)}</td>
                      <td>{percent(run.extractionFailureRate)}</td>
                      <td>{formatDateTime(run.createdAt)}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </>
      )}
    </div>
  );
}
