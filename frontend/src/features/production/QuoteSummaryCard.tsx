import type { LoadState } from '../../shared/hooks/useLoad';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import type { QuoteView } from './jobDetailApi';
import {
  formatAmount,
  formatDateTime,
  quoteStatusLabel,
  textOrDash,
} from './jobDetailFormat';

// 현재 견적 카드. 견적이 없으면 빈 안내
export function QuoteSummaryCard({ quote }: { quote: QuoteView | null }) {
  if (!quote) {
    return (
      <section className="c06-card" aria-labelledby="c06-quote-title">
        <h2 id="c06-quote-title">현재 견적</h2>
        <EmptyView message="등록된 견적이 없습니다. 운영자가 견적을 등록하면 이곳에서 확인하고 결제할 수 있습니다." />
      </section>
    );
  }
  return (
    <section className="c06-card" aria-labelledby="c06-quote-title">
      <h2 id="c06-quote-title">현재 견적</h2>
      <dl className="c06-details">
        <div>
          <dt>견적 금액</dt>
          <dd className="c06-amount">{formatAmount(quote.amount, quote.currency)}</dd>
        </div>
        <div>
          <dt>상태</dt>
          <dd>{quoteStatusLabel(quote.status)}</dd>
        </div>
        <div>
          <dt>견적 유효 기한</dt>
          <dd>{formatDateTime(quote.expiresAt)}</dd>
        </div>
        <div>
          <dt>동의 일시</dt>
          <dd>{formatDateTime(quote.agreedAt)}</dd>
        </div>
        <div className="c06-details-wide">
          <dt>산정 사유</dt>
          <dd className="c06-reason">{textOrDash(quote.reason)}</dd>
        </div>
      </dl>
    </section>
  );
}

// 견적 이력. 2건 이상일 때만 구역을 만들고, 조회 오류는 이 구역 안에서만 처리
export function QuoteHistorySection({
  state,
  onRetry,
}: {
  state: LoadState<QuoteView[]>;
  onRetry: () => void;
}) {
  if (state.status === 'ready' && state.data.length < 2) return null;
  return (
    <section className="c06-card" aria-labelledby="c06-history-title">
      <h2 id="c06-history-title">견적 이력</h2>
      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView message={state.message} onRetry={onRetry} />
      )}
      {state.status === 'ready' && (
        <div className="c06-table-wrap">
          <table className="c06-table">
            <thead>
              <tr>
                <th scope="col">견적 번호</th>
                <th scope="col">금액</th>
                <th scope="col">상태</th>
                <th scope="col">산정 사유</th>
                <th scope="col">유효기간</th>
                <th scope="col">동의일시</th>
              </tr>
            </thead>
            <tbody>
              {state.data.map((quote) => (
                <tr key={quote.id}>
                  <th scope="row">#{quote.id}</th>
                  <td>{formatAmount(quote.amount, quote.currency)}</td>
                  <td>{quoteStatusLabel(quote.status)}</td>
                  <td>{textOrDash(quote.reason)}</td>
                  <td>{formatDateTime(quote.expiresAt)}</td>
                  <td>{formatDateTime(quote.agreedAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
