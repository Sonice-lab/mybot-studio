// O07 자동 테스트: 3기준 결과표 + 질문별 판정 + 실행 이력 + "재테스트" (API-05-03·04·06)
// 구분해서 보여 줌: 테스트 실행 실패(검색 오류 등) / 품질 미통과 / 통과 (화면 설계 O07)
// 질문 문구는 작업 상세의 테스트 질문에서 id로 찾아 붙임 (결과 응답에는 id만 있음)
import { useCallback, useRef, useState } from 'react';
import { ApiError } from '../../shared/api/ApiError';
import { useLoad } from '../../shared/hooks/useLoad';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { formatDateTime } from '../production/jobDetailFormat';
import { knowledgeApi } from './knowledgeApi';
import {
  canRetest,
  EXTRACTION_FAIL_MAX,
  isRunning,
  pagesText,
  percent,
  runStatusLabel,
  SEARCH_PASS_MIN,
} from './knowledgeFormat';
import { StatusTag } from './StatusTag';
import type { JobDetail, TestQuestion, TestRun } from './types';

interface Props {
  job: JobDetail;
  runs: TestRun[]; // 최신순
  onChanged: () => void;
}

export function TestRunSection({ job, runs, onChanged }: Props) {
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  // 사용자가 이력에서 고른 실행. 없으면 가장 최근 실행
  const [pickedId, setPickedId] = useState<string | null>(null);
  const resultHeading = useRef<HTMLHeadingElement>(null);
  const selected = runs.find((run) => run.id === pickedId) ?? runs[0] ?? null;

  function selectResult(runId: string) {
    setPickedId(runId);
    const heading = resultHeading.current;
    heading?.focus({ preventScroll: true });
    heading?.scrollIntoView({
      block: 'start',
      behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth',
    });
  }

  const retest = async () => {
    setPending(true);
    setError(null);
    setPickedId(null); // 새 실행이 생기면 그 결과를 보여 줌
    try {
      await knowledgeApi.retest(job.id);
    } catch (e) {
      setError(
        e instanceof ApiError
          ? e.message
          : '재테스트를 시작하지 못했습니다. 잠시 후 다시 시도해 주세요.',
      );
    } finally {
      setPending(false);
      onChanged();
    }
  };

  return (
    <article className="bot-card">
      {selected && (
        <h3 ref={resultHeading} className="o07-test-result-heading" tabIndex={-1}>
          {runs.length - runs.indexOf(selected)}차 테스트
        </h3>
      )}

      {runs.length === 0 ? (
        <EmptyView message="아직 자동 테스트 결과가 없습니다. 자료 생성이 끝나면 자동으로 실행됩니다." />
      ) : (
        selected && (
          <RunDetail
            key={`${selected.id}:${selected.status}`}
            run={selected}
            questions={job.latestSubmission?.testQuestions ?? []}
          />
        )
      )}

      {canRetest(job) && (
        <p>
          <SubmitButton
            type="button"
            pending={pending}
            pendingText="요청 중…"
            className="button button--primary"
            onClick={() => void retest()}
          >
            재테스트
          </SubmitButton>{' '}
          <span className="bot-muted">
            질문이나 설정을 고친 뒤 같은 자료로 다시 채점합니다.
          </span>
        </p>
      )}
      {error && (
        <p className="bot-error" role="alert">
          {error}
        </p>
      )}

      {runs.length > 1 && (
        <>
          <h3>테스트 이력</h3>
          <div className="kn-table-wrap">
            <table className="kn-table">
              <caption className="kn-sr-only">자동 테스트 실행 이력</caption>
              <thead>
                <tr>
                  <th scope="col">차수</th>
                  <th scope="col">실행 시각</th>
                  <th scope="col">상태</th>
                  <th scope="col">결과</th>
                  <th scope="col">
                    <span className="kn-sr-only">결과 보기</span>
                  </th>
                </tr>
              </thead>
              <tbody>
                {runs.map((run, index) => (
                  <tr key={run.id}>
                    <td>{runs.length - index}차</td>
                    <td>{formatDateTime(run.createdAt)}</td>
                    <td>{runStatusLabel(run.status)}</td>
                    <td>
                      <Verdict run={run} />
                    </td>
                    <td>
                      <button
                        type="button"
                        className="button"
                        aria-pressed={selected?.id === run.id}
                        disabled={selected?.id === run.id}
                        onClick={() => selectResult(run.id)}
                      >
                        {selected?.id === run.id ? '보는 중' : '결과 보기'}
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}
    </article>
  );
}

// 실행 한 건의 종합 판정 한 줄
function Verdict({ run }: { run: TestRun }) {
  if (isRunning(run.status)) return <StatusTag tone="off">채점 중</StatusTag>;
  if (run.status === 'FAILED') {
    return <StatusTag tone="warn">실행 실패</StatusTag>;
  }
  return run.passed ? (
    <StatusTag tone="on">통과</StatusTag>
  ) : (
    <StatusTag tone="warn">품질 미통과</StatusTag>
  );
}

// 선택한 실행의 3기준 + 질문별 결과. 질문별 결과는 상세 API를 따로 불러옴
function RunDetail({
  run,
  questions,
}: {
  run: TestRun;
  questions: TestQuestion[];
}) {
  const load = useCallback(() => knowledgeApi.getTestRun(run.id), [run.id]);
  const { state, reload } = useLoad(load, '테스트 결과를 불러오지 못했습니다.');

  const graded = run.status === 'SUCCEEDED';
  const criteria = [
    {
      name: '고객 질문 찾기 성공률',
      rule: `${percent(SEARCH_PASS_MIN)} 이상`,
      value: percent(run.searchPassRate),
      ok: run.searchPassRate !== null && run.searchPassRate >= SEARCH_PASS_MIN,
      known: graded && run.searchPassRate !== null,
    },
    {
      name: '범위 외 질문 거절',
      rule: '2개 모두 거절',
      value:
        run.outOfScopePassed === null
          ? '-'
          : run.outOfScopePassed
            ? '2/2 거절'
            : '거절 못한 질문 있음',
      ok: run.outOfScopePassed === true,
      known: graded && run.outOfScopePassed !== null,
    },
    {
      name: '글자 추출 실패율',
      rule: `${percent(EXTRACTION_FAIL_MAX)} 이하`,
      value: percent(run.extractionFailureRate),
      ok:
        run.extractionFailureRate !== null &&
        run.extractionFailureRate <= EXTRACTION_FAIL_MAX,
      known: graded && run.extractionFailureRate !== null,
    },
  ];

  return (
    <>
      <p>
        <strong>종합 결과:</strong> <Verdict run={run} />{' '}
        <span className="bot-muted">
          · 실행 시각: {formatDateTime(run.createdAt)} (v{run.versionId})
        </span>
      </p>
      {run.status === 'FAILED' && (
        <p className="bot-error" role="alert">
          테스트를 끝까지 실행하지 못했습니다(검색 오류 등). 품질이 낮은 것과는
          다릅니다. 재테스트를 해 주세요.
        </p>
      )}
      {isRunning(run.status) && (
        <p role="status">
          채점하고 있습니다. 끝나면 결과가 자동으로 나타납니다.
        </p>
      )}

      <div className="kn-table-wrap">
        <table className="kn-table">
          <caption className="kn-sr-only">합격 기준 3가지 결과</caption>
          <thead>
            <tr>
              <th scope="col">테스트 항목</th>
              <th scope="col">통과 기준</th>
              <th scope="col">결과</th>
              <th scope="col">판정</th>
            </tr>
          </thead>
          <tbody>
            {criteria.map((c) => (
              <tr key={c.name}>
                <th scope="row">{c.name}</th>
                <td>{c.rule}</td>
                <td>{c.value}</td>
                <td>
                  {!c.known ? (
                    '-'
                  ) : c.ok ? (
                    <StatusTag tone="on">충족</StatusTag>
                  ) : (
                    <StatusTag tone="warn">미충족</StatusTag>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      {graded && state.status === 'loading' && <LoadingView />}
      {graded && state.status === 'error' && (
        <ErrorView message={state.message} onRetry={reload} />
      )}
      {graded && state.status === 'ready' && (
        <ResultTable run={state.data} questions={questions} />
      )}
    </>
  );
}

function ResultTable({
  run,
  questions,
}: {
  run: TestRun;
  questions: TestQuestion[];
}) {
  const byId = new Map(questions.map((q) => [q.id, q]));
  const results = run.results ?? [];
  if (results.length === 0)
    return <EmptyView message="질문별 결과가 없습니다." />;

  return (
    <>
      <h3 id="o07-question-test-heading" className="o07-question-test-heading">질문별 테스트</h3>
      <div className="kn-table-wrap o07-question-test-scroll" tabIndex={0} role="region" aria-labelledby="o07-question-test-heading">
        <table className="kn-table">
          <caption className="kn-sr-only">질문별 테스트 결과와 근거 페이지</caption>
          <thead>
            <tr>
              <th scope="col">질문</th>
              <th scope="col">종류</th>
              <th scope="col">기대 페이지</th>
              <th scope="col">찾은 근거 페이지</th>
              <th scope="col">테스트 결과</th>
            </tr>
          </thead>
          <tbody>
            {results.map((r) => {
              const question = byId.get(r.questionId);
              return (
                <tr key={r.questionId}>
                  <td className="kn-question">
                    {question?.text ?? `질문 #${r.questionId}`}
                  </td>
                  <td className="kn-nowrap">
                    {question?.kind === 'OUTSIDE' ? '범위 외' : '고객'}
                  </td>
                  <td className="kn-nowrap">{pagesText(r.expectedPages)}</td>
                  <td className="kn-nowrap">{pagesText(r.matchedPages)}</td>
                  <td className="kn-verdict">
                    <div className="o07-verdict-detail">
                      <StatusTag tone={r.passed ? 'on' : 'warn'}>
                        {r.passed ? '통과' : '실패'}
                      </StatusTag>
                      <span className="bot-muted">{r.reason}</span>
                    </div>
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
    </>
  );
}
