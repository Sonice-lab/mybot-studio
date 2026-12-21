// O03 견적 탭: 현재 견적(API-03-03)과 견적 이력(API-03-13)
import { useCallback } from 'react';
import { generatePath, Link } from 'react-router';
import { paths } from '../../app/router/paths';
import { useLoad } from '../../shared/hooks/useLoad';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { jobDetailApi, type AdminJobDetail } from './jobDetailApi';
import {
  formatAmount,
  formatDateTime,
  hasAction,
  quoteStatusLabel,
  showQuoteBlockedNotice,
  textOrDash,
} from './jobDetailFormat';
import { QuoteBlockedNotice } from './QuoteBlockedNotice';

const LOAD_FAILED = '견적 이력을 불러오지 못했습니다.';

export function QuoteTab({
  job,
  actions,
}: {
  job: AdminJobDetail;
  actions: readonly string[];
}) {
  const load = useCallback(() => jobDetailApi.listQuotes(job.id), [job.id]);
  const { state, reload } = useLoad(load, LOAD_FAILED);
  const quote = job.latestQuote;
  const history = state.status === 'ready' ? state.data.items : null;
  const nothing = !quote && history !== null && history.length === 0;

  return (
    <div>
      {hasAction(actions, 'REGISTER_QUOTE') && (
        <p>
          <Link
            className="button o03-primary"
            to={generatePath(paths.O06, { jobId: job.id })}
          >
            견적 등록
          </Link>
        </p>
      )}
      {showQuoteBlockedNotice(actions) && (
        <QuoteBlockedNotice jobId={job.id} submission={job.latestSubmission} />
      )}

      {quote && (
        <>
          <h3>현재 견적</h3>
          <dl className="o03-facts">
            <div>
              <dt>견적 ID</dt>
              <dd>{quote.id}</dd>
            </div>
            <div>
              <dt>제출본 ID</dt>
              <dd>{quote.submissionId}</dd>
            </div>
            <div>
              <dt>금액</dt>
              <dd>{formatAmount(quote.amount, quote.currency)}</dd>
            </div>
            <div>
              <dt>상태</dt>
              <dd>{quoteStatusLabel(quote.status)}</dd>
            </div>
            <div>
              <dt>사유</dt>
              <dd>{textOrDash(quote.reason)}</dd>
            </div>
            <div>
              <dt>만료일시</dt>
              <dd>{formatDateTime(quote.expiresAt)}</dd>
            </div>
            <div>
              <dt>동의일시</dt>
              <dd>{formatDateTime(quote.agreedAt)}</dd>
            </div>
          </dl>
        </>
      )}

      {!quote && state.status === 'loading' && <LoadingView />}
      {!quote && state.status === 'error' && (
        <ErrorView message={state.message} onRetry={reload} />
      )}
      {nothing && <EmptyView message="등록된 견적이 없습니다." />}

      {(quote || (history && history.length > 0)) && (
        <>
          <h3>견적 이력</h3>
          {state.status === 'loading' && <LoadingView />}
          {quote && state.status === 'error' && (
            <ErrorView message={state.message} onRetry={reload} />
          )}
          {history && history.length === 0 && (
            <p className="o03-muted">견적 이력이 없습니다.</p>
          )}
          {history && history.length > 0 && (
            <div className="o03-table-wrap">
              <table className="o03-table">
                <thead>
                  <tr>
                    <th scope="col">견적 ID</th>
                    <th scope="col">제출본 ID</th>
                    <th scope="col">금액</th>
                    <th scope="col">상태</th>
                    <th scope="col">사유</th>
                    <th scope="col">만료일시</th>
                    <th scope="col">동의일시</th>
                  </tr>
                </thead>
                <tbody>
                  {history.map((item) => (
                    <tr key={item.id}>
                      <td>{item.id}</td>
                      <td>{item.submissionId}</td>
                      <td>{formatAmount(item.amount, item.currency)}</td>
                      <td>{quoteStatusLabel(item.status)}</td>
                      <td>{textOrDash(item.reason)}</td>
                      <td>{formatDateTime(item.expiresAt)}</td>
                      <td>{formatDateTime(item.agreedAt)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </>
      )}
    </div>
  );
}
