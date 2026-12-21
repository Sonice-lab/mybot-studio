// O03 자료 탭: 현재 제출본, 테스트 질문 요약, 제출 이력(API-03-06 첫 페이지)
import { useCallback } from 'react';
import { generatePath, Link } from 'react-router';
import { paths } from '../../app/router/paths';
import { useLoad } from '../../shared/hooks/useLoad';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { pagesText } from '../knowledge/knowledgeFormat';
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
          <dt>버전</dt>
          <dd>{submission.version}차</dd>
        </div>
        <div>
          <dt>파일명</dt>
          <dd>{submission.fileName}</dd>
        </div>
        <div>
          <dt>크기</dt>
          <dd>{formatBytes(submission.sizeBytes)}</dd>
        </div>
        <div>
          <dt>쪽수</dt>
          <dd>{submission.pageCount}쪽</dd>
        </div>
        <div>
          <dt>사이트 이름</dt>
          <dd>{submission.siteName}</dd>
        </div>
        <div>
          <dt>연락처 안내</dt>
          <dd>{textOrDash(submission.contactText)}</dd>
        </div>
        <div>
          <dt>연락처 주소</dt>
          <dd>{textOrDash(submission.contactUrl)}</dd>
        </div>
        <div>
          <dt>제출일시</dt>
          <dd>{formatDateTime(submission.createdAt)}</dd>
        </div>
      </dl>

      <h3>테스트 질문 요약</h3>
      <p>
        활성 고객 질문 {summary.customerCount}개 · 기대 페이지 설정{' '}
        {summary.customerWithPages}개 · 활성 범위 밖 질문{' '}
        {summary.outsideCount}개
      </p>
      {submission.testQuestions.length === 0 ? (
        <p className="o03-muted">등록된 테스트 질문이 없습니다.</p>
      ) : (
        <ul className="o03-plain-list">
          {submission.testQuestions.map((question) => (
            <li key={question.id}>
              <span className="o03-muted">
                [{questionKindLabel(question.kind)}
                {question.enabled ? '' : ' · 사용 안 함'}]
              </span>{' '}
              {question.text}
              {question.kind === 'CUSTOMER' && (
                <span className="o03-muted">
                  {' '}
                  (기대 페이지 {pagesText(question.expectedPages)})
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
  const load = useCallback(() => jobDetailApi.listSubmissions(job.id), [job.id]);
  const { state, reload } = useLoad(load, LOAD_FAILED);
  const submission = job.latestSubmission;

  const history =
    state.status === 'ready' ? state.data.items : null;
  const nothing = !submission && history !== null && history.length === 0;

  return (
    <div>
      <p>
        <Link
          className="button"
          to={generatePath(paths.O05, { jobId: job.id })}
        >
          자료 검토(O05)로 이동
        </Link>
      </p>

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
                    <th scope="col">버전</th>
                    <th scope="col">파일명</th>
                    <th scope="col">쪽수</th>
                    <th scope="col">크기</th>
                    <th scope="col">사이트 이름</th>
                    <th scope="col">제출일시</th>
                  </tr>
                </thead>
                <tbody>
                  {history.map((item) => (
                    <tr key={item.id}>
                      <td>{item.version}차</td>
                      <td>{item.fileName}</td>
                      <td>{item.pageCount}쪽</td>
                      <td>{formatBytes(item.sizeBytes)}</td>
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
