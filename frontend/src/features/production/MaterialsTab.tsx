// O03 자료 탭: 현재 제출본, 테스트 질문 요약, 제출 이력(API-03-06 첫 페이지)
import { useCallback } from 'react';
import { useLoad } from '../../shared/hooks/useLoad';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import {
  jobDetailApi,
  type AdminJobDetail,
  type SubmissionView,
} from './jobDetailApi';
import {
  formatBytes,
  formatDateTime,
  questionKindLabel,
  summarizeQuestions,
  textOrDash,
} from './jobDetailFormat';

const LOAD_FAILED = '제출 이력을 불러오지 못했습니다.';

function CurrentSubmission({ submission }: { submission: SubmissionView }) {
  const summary = summarizeQuestions(submission.testQuestions);
  return (
    <>
      <h3>현재 제출본</h3>
      <dl className="o03-facts">
        <div>
          <dt>제출 버전</dt>
          <dd>v{submission.version}</dd>
        </div>
        <div>
          <dt>파일명</dt>
          <dd>{submission.fileName}</dd>
        </div>
        <div>
          <dt>파일 크기</dt>
          <dd>{formatBytes(submission.sizeBytes)}</dd>
        </div>
        <div>
          <dt>총 페이지 수</dt>
          <dd>{submission.pageCount}페이지</dd>
        </div>
        <div>
          <dt>사이트명</dt>
          <dd>{submission.siteName}</dd>
        </div>
        <div>
          <dt>사이트 문의처</dt>
          <dd>{textOrDash(submission.contactText)}</dd>
        </div>
        <div>
          <dt>사이트 문의처 URL</dt>
          <dd>{textOrDash(submission.contactUrl)}</dd>
        </div>
        <div>
          <dt>제출 일시</dt>
          <dd>{formatDateTime(submission.createdAt)}</dd>
        </div>
      </dl>

      <h3>테스트 질문 요약</h3>
      <p>
        활성 고객 질문 {summary.customerCount}개 · 기대 결과 설정{' '}
        {summary.customerWithPages}개 · 활성 범위 외 질문 {summary.outsideCount}
        개
      </p>
      {submission.testQuestions.length === 0 ? (
        <p className="o03-muted">등록된 테스트 질문이 없습니다.</p>
      ) : (
        <ul className="o03-plain-list">
          {submission.testQuestions.map((question) => (
            <li key={question.id}>
              <span className="o03-muted">
                [
                {question.kind === 'OUTSIDE'
                  ? '범위 외 질문'
                  : questionKindLabel(question.kind)}
                {question.enabled ? '' : ' · 사용 안 함'}]
              </span>{' '}
              {question.text}
              {question.kind === 'CUSTOMER' && (
                <span className="o03-muted">
                  {' '}
                  (기대 결과 :{' '}
                  {question.expectedPages
                    ?.map((page) => `${page}p`)
                    .join(', ') || '미설정'}
                  )
                </span>
              )}
            </li>
          ))}
        </ul>
      )}
    </>
  );
}

export function MaterialsTab({ job }: { job: AdminJobDetail }) {
  const load = useCallback(
    () => jobDetailApi.listSubmissions(job.id),
    [job.id],
  );
  const { state, reload } = useLoad(load, LOAD_FAILED);
  const submission = job.latestSubmission;

  const history = state.status === 'ready' ? state.data.items : null;
  const nothing = !submission && history !== null && history.length === 0;

  return (
    <div>
      {submission && <CurrentSubmission submission={submission} />}

      {!submission && state.status === 'loading' && <LoadingView />}
      {nothing && <EmptyView message="아직 제출된 자료가 없습니다." />}

      {(submission || (history && history.length > 0)) && (
        <>
          <h3>제출 이력</h3>
          {state.status === 'loading' && <LoadingView />}
          {state.status === 'error' && (
            <ErrorView message={state.message} onRetry={reload} />
          )}
          {history && history.length === 0 && (
            <p className="o03-muted">이전 제출 이력이 없습니다.</p>
          )}
          {history && history.length > 0 && (
            <div className="o03-table-wrap">
              <table className="o03-table">
                <thead>
                  <tr>
                    <th scope="col">제출 버전</th>
                    <th scope="col">파일명</th>
                    <th scope="col">파일 크기</th>
                    <th scope="col">총 페이지 수</th>
                    <th scope="col">사이트명</th>
                    <th scope="col">제출 일시</th>
                  </tr>
                </thead>
                <tbody>
                  {history.map((item) => (
                    <tr key={item.id}>
                      <td>v{item.version}</td>
                      <td>{item.fileName}</td>
                      <td>{formatBytes(item.sizeBytes)}</td>
                      <td>{item.pageCount}페이지</td>
                      <td>{item.siteName}</td>
                      <td>{formatDateTime(item.createdAt)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </>
      )}

      {!submission && state.status === 'error' && (
        <ErrorView message={state.message} onRetry={reload} />
      )}
    </div>
  );
}
