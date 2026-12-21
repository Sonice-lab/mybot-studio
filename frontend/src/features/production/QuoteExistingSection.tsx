// O06 등록 결과·기존 견적 요약과 견적 이력 (API-03-13)
import { generatePath, Link } from 'react-router';
import { paths } from '../../app/router/paths';
import type { LoadState } from '../../shared/hooks/useLoad';
import { ErrorView } from '../../shared/ui/ErrorView';
import type { CursorPage, QuoteView } from './jobDetailApi';
import {
  formatAmount,
  formatDateTime,
  quoteStatusLabel,
  textOrDash,
} from './jobDetailFormat';

function QuoteLinks({ jobId, roomId }: { jobId: string; roomId: string }) {
  return (
    <p className="o06-actions">
      <Link
        className="button o06-primary"
        to={generatePath(paths.O04, { roomId })}
      >
        상담방으로 이동
      </Link>
      <Link
        className="button"
        to={`${generatePath(paths.O03, { jobId })}?tab=quote`}
      >
        작업 상세에서 확인
      </Link>
    </p>
  );
}

function QuoteSummary({ quote }: { quote: QuoteView }) {
  return (
    <dl className="o06-facts">
      <div>
        <dt>견적 번호</dt>
        <dd>#{quote.id}</dd>
      </div>
      <div>
        <dt>제출본</dt>
        <dd>#{quote.submissionId}</dd>
      </div>
      <div>
        <dt>견적 금액</dt>
        <dd>{formatAmount(quote.amount, quote.currency)}</dd>
      </div>
      <div>
        <dt>상태</dt>
        <dd>
          <span className="o06-badge">{quoteStatusLabel(quote.status)}</span>
        </dd>
      </div>
      <div>
        <dt>만료 일시</dt>
        <dd>{formatDateTime(quote.expiresAt)}</dd>
      </div>
      <div>
        <dt>동의 일시</dt>
        <dd>{formatDateTime(quote.agreedAt)}</dd>
      </div>
      <div className="o06-facts__wide">
        <dt>산정 사유</dt>
        <dd className="o06-reason">{textOrDash(quote.reason)}</dd>
      </div>
    </dl>
  );
}

// registered: 방금 등록한 견적이면 성공 안내, 아니면 "이미 등록됨" 안내
export function QuoteExistingSection({
  jobId,
  roomId,
  quote,
  registered,
}: {
  jobId: string;
  roomId: string;
  quote: QuoteView | null;
  registered: boolean;
}) {
  return (
    <section className="o06-card" aria-labelledby="o06-existing-title">
      <h2 id="o06-existing-title">
        {registered ? '등록된 견적' : '현재 견적'}
      </h2>
      {registered ? (
        <p className="o06-success" role="status">
          견적을 등록했습니다. 고객 상담방과 알림으로 안내되었습니다.
        </p>
      ) : (
        <p className="o06-note" role="status">
          이미 견적이 등록된 작업입니다. 현재 버전에서는 견적 수정 및 재등록을
          지원하지 않습니다.
        </p>
      )}
      {quote ? (
        <QuoteSummary quote={quote} />
      ) : (
        <p className="o06-muted">현재 유효한 견적 정보가 없습니다.</p>
      )}
      <QuoteLinks jobId={jobId} roomId={roomId} />
    </section>
  );
}

// 이력이 1건 이상일 때만 표시. 조회 오류는 이 구역 안에서만 처리
export function QuoteHistorySection({
  state,
  onRetry,
}: {
  state: LoadState<CursorPage<QuoteView>>;
  onRetry: () => void;
}) {
  if (state.status === 'loading') return null;
  if (state.status === 'error') {
    return (
      <section className="o06-card" aria-labelledby="o06-history-title">
        <h2 id="o06-history-title">견적 이력</h2>
        <ErrorView message={state.message} onRetry={onRetry} />
      </section>
    );
  }
  const items = state.data.items;
  if (items.length === 0) return null;

  return (
    <section className="o06-card" aria-labelledby="o06-history-title">
      <h2 id="o06-history-title">견적 이력</h2>
      <div className="o06-table-wrap">
        <table className="o06-table">
          <thead>
            <tr>
              <th scope="col">견적</th>
              <th scope="col">제출본</th>
              <th scope="col">금액</th>
              <th scope="col">상태</th>
              <th scope="col">산정 사유</th>
              <th scope="col">만료 일시</th>
              <th scope="col">동의 일시</th>
            </tr>
          </thead>
          <tbody>
            {items.map((item) => (
              <tr key={item.id}>
                <td>#{item.id}</td>
                <td>#{item.submissionId}</td>
                <td>{formatAmount(item.amount, item.currency)}</td>
                <td>{quoteStatusLabel(item.status)}</td>
                <td className="o06-reason">{textOrDash(item.reason)}</td>
                <td>{formatDateTime(item.expiresAt)}</td>
                <td>{formatDateTime(item.agreedAt)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  );
}
