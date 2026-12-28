import { useCallback } from 'react';
import { generatePath, Link, useParams, useSearchParams } from 'react-router';
import { paths } from '../../app/router/paths';
import {
  formatAmount,
  paymentKindLabel,
} from '../../features/payment/paymentFormat';
import { getPaymentOrder } from '../../features/production/productionPaymentApi';
import { jobDetailApi } from '../../features/production/jobDetailApi';
import {
  formatDateTime,
  orderStatusLabel,
} from '../../features/production/jobDetailFormat';
import { JobDetailStatusBadge } from '../../features/production/JobDetailStatusBadge';
import { useLoad } from '../../shared/hooks/useLoad';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import '../../features/payment/paymentManage.css';

function PaymentDetail({ orderId }: { orderId: string }) {
  const [params] = useSearchParams();
  const loadOrder = useCallback(() => getPaymentOrder(orderId), [orderId]);
  const { state, reload } = useLoad(
    loadOrder,
    '주문 정보를 불러오지 못했습니다.',
  );
  const order = state.status === 'ready' ? state.data : null;
  const linkedJobId =
    order?.kind === 'PRODUCTION'
      ? (order.productionJobId ?? params.get('jobId'))
      : null;
  const loadJob = useCallback(
    () => (linkedJobId ? jobDetailApi.get(linkedJobId) : Promise.resolve(null)),
    [linkedJobId],
  );
  const job = useLoad(loadJob, '제작 작업 정보를 불러오지 못했습니다.');
  const linkedJob =
    job.state.status === 'ready' &&
    job.state.data?.id === linkedJobId &&
    job.state.data?.botId === order?.botId
      ? job.state.data
      : null;

  return (
    <section className="o10-page o10-detail-page">
      <header className="o10-heading">
        <h1>결제 상세</h1>
        <div className="o10-header-actions">
          <Link className="button" to={paths.O10}>
            결제 목록
          </Link>
          {linkedJob ? (
            <Link
              className="button o10-primary"
              to={generatePath(paths.O04, { roomId: linkedJob.roomId })}
            >
              상담방으로 이동
            </Link>
          ) : (
            <button type="button" className="button o10-primary" disabled>
              상담방으로 이동
            </button>
          )}
        </div>
      </header>

      <section className="o10-card">
        <div className="o10-heading">
          <h2>주문 상세</h2>
          <button
            className="button"
            onClick={reload}
            disabled={state.status === 'loading'}
          >
            재조회
          </button>
        </div>
        {state.status === 'loading' && <LoadingView />}
        {state.status === 'error' && (
          <ErrorView
            message={state.message}
            onRetry={state.httpStatus === 403 ? undefined : reload}
          />
        )}
        {order && (
          <dl className="o10-details">
            <div>
              <dt>주문 번호</dt>
              <dd>{order.id}</dd>
            </div>
            <div>
              <dt>결제 유형</dt>
              <dd>{paymentKindLabel(order.kind)}</dd>
            </div>
            <div>
              <dt>결제 금액</dt>
              <dd>{formatAmount(order.amount, order.currency)}</dd>
            </div>
            <div>
              <dt>주문 상태</dt>
              <dd>
                <JobDetailStatusBadge status={order.status}>
                  {orderStatusLabel(order.status)}
                </JobDetailStatusBadge>
              </dd>
            </div>
            {/* TODO #75: 주문 상세 API에 PG 검증 상태가 연동되면 다시 표시
            <div>
              <dt>검증 상태</dt>
              <dd>{order.verificationStatus || '-'}</dd>
            </div>
            */}
            <div>
              <dt>PG 결제 ID</dt>
              <dd>{order.pgPaymentId}</dd>
            </div>
            <div>
              <dt>주문 만료 일시</dt>
              <dd>{formatDateTime(order.expiresAt)}</dd>
            </div>
            <div>
              <dt>결제 번호</dt>
              <dd>{order.paymentId ?? '-'}</dd>
            </div>
          </dl>
        )}
      </section>
      {order && (
        <section className="o10-card">
          <div className="o10-heading">
            <h2>연결 정보</h2>
            {linkedJob && (
              <Link
                className="button"
                to={generatePath(paths.O03, { jobId: linkedJob.id })}
              >
                작업 상세
              </Link>
            )}
          </div>
          <dl className="o10-details o10-connection-details">
            <div>
              <dt>고객 ID</dt>
              <dd>{order.customerId ?? '-'}</dd>
            </div>
            <div>
              <dt>고객명</dt>
              <dd>{order.customerName || '-'}</dd>
            </div>
            <div>
              <dt>사이트명</dt>
              <dd className="o03-quote-reason-scroll" tabIndex={linkedJob?.latestSubmission?.siteName ? 0 : undefined}>
                {linkedJob?.latestSubmission?.siteName || '-'}
              </dd>
            </div>
            <div>
              <dt>챗봇 ID</dt>
              <dd>{order.botId}</dd>
            </div>
            <div>
              <dt>제작 작업 ID</dt>
              <dd>{linkedJobId ?? '-'}</dd>
            </div>
            <div>
              <dt>견적 ID</dt>
              <dd>{order.quoteId ?? '-'}</dd>
            </div>
          </dl>
        </section>
      )}
    </section>
  );
}

export function O10PaymentDetailPage() {
  const { orderId = '' } = useParams();
  return <PaymentDetail key={orderId} orderId={orderId} />;
}
