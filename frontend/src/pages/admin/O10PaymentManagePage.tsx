import { useState } from 'react';
import {
  generatePath,
  Link,
  Navigate,
  useNavigate,
  useSearchParams,
} from 'react-router';
import { paths } from '../../app/router/paths';
import { usePaymentHistory } from '../../features/payment/usePaymentHistory';
import {
  formatAmount,
  paymentKindLabel,
  paymentStatusLabel,
} from '../../features/payment/paymentFormat';
import { formatDateTime } from '../../features/production/jobDetailFormat';
import { JobDetailStatusBadge } from '../../features/production/JobDetailStatusBadge';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import '../../features/payment/paymentManage.css';

function PaymentList() {
  const navigate = useNavigate();
  const [input, setInput] = useState('');
  const { state, more, reload, loadMore } = usePaymentHistory();

  return (
    <section className="o10-page o10-list-page">
      <header className="o10-heading">
        <h1>결제 관리</h1>
        <form
          className="o10-search"
          onSubmit={(event) => {
            event.preventDefault();
            const orderId = input.trim();
            if (orderId)
              navigate(
                generatePath(paths.O10_DETAIL, {
                  orderId: encodeURIComponent(orderId),
                }),
              );
          }}
        >
          <input
            id="o10-order-id"
            aria-label="주문 번호"
            value={input}
            onChange={(event) => setInput(event.target.value)}
            placeholder="주문 번호 입력"
            required
          />
          <button className="button o10-primary" type="submit">
            조회
          </button>
        </form>
      </header>
      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView
          message={state.error.message}
          onRetry={state.error.retryable ? reload : undefined}
        />
      )}
      {state.status === 'ready' &&
        (state.items.length === 0 ? (
          <p className="o10-empty">결제 내역이 없습니다.</p>
        ) : (
          <>
            <div className="o10-table-wrap">
              <table className="o10-table">
                <thead>
                  <tr>
                    <th scope="col">주문 번호</th>
                    <th scope="col">챗봇 ID</th>
                    <th scope="col">결제 유형</th>
                    <th scope="col">금액</th>
                    <th scope="col">결제 상태</th>
                    <th scope="col">결제 일시</th>
                    <th scope="col">상세</th>
                  </tr>
                </thead>
                <tbody>
                  {state.items.map((payment) => (
                    <tr key={payment.id}>
                      <td className="o10-order-number">{payment.orderId}</td>
                      <td>{payment.botId}</td>
                      <td>{paymentKindLabel(payment.kind)}</td>
                      <td>{formatAmount(payment.amount, payment.currency)}</td>
                      <td>
                        <JobDetailStatusBadge status={payment.status}>
                          {paymentStatusLabel(payment.status)}
                        </JobDetailStatusBadge>
                      </td>
                      <td>{formatDateTime(payment.paidAt)}</td>
                      <td>
                        <Link
                          className="button"
                          to={{
                            pathname: generatePath(paths.O10_DETAIL, {
                              orderId: payment.orderId,
                            }),
                            search: payment.productionJobId
                              ? new URLSearchParams({
                                  jobId: payment.productionJobId,
                                }).toString()
                              : '',
                          }}
                          aria-label={`주문 ${payment.orderId} 상세 보기`}
                        >
                          상세 보기
                        </Link>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            {more === 'error' && (
              <p role="alert">추가 결제 내역을 불러오지 못했습니다.</p>
            )}
            {state.nextCursor && (
              <div className="o10-actions">
                <button
                  className="button"
                  disabled={more === 'loading'}
                  onClick={() => void loadMore()}
                >
                  {more === 'loading' ? '불러오는 중…' : '더 보기'}
                </button>
              </div>
            )}
          </>
        ))}
    </section>
  );
}

export function O10PaymentManagePage() {
  const [params] = useSearchParams();
  const orderId = params.get('orderId');
  const jobId = params.get('jobId');
  if (orderId) {
    return (
      <Navigate
        replace
        to={{
          pathname: generatePath(paths.O10_DETAIL, {
            orderId: encodeURIComponent(orderId),
          }),
          search: jobId ? new URLSearchParams({ jobId }).toString() : '',
        }}
      />
    );
  }
  return <PaymentList />;
}
