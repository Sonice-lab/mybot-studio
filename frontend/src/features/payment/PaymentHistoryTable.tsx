import { Fragment, useEffect, useState } from 'react';
import { generatePath, Link, useNavigate } from 'react-router';
import { paths } from '../../app/router/paths';
import { useAuth } from '../../app/providers/useAuth';
import { loadSubmissionSiteNames } from './paymentSiteNames';
import { refundApi } from '../refund/refundApi';
import {
  readRefundLink,
  rememberRefundLink,
} from '../refund/refundLinkSession';
import { hasAction } from '../refund/refundFormat';
import { ApiError } from '../../shared/api/ApiError';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { paymentApi, type PaymentView } from './paymentApi';
import {
  botLabel,
  formatAmount,
  formatDateTime,
  paymentKindLabel,
  paymentStatusLabel,
  refundIneligibleMessage,
  refundIneligibleSummary,
} from './paymentFormat';
import '../production/jobDetail.css';
import './paymentHistory.css';

interface PaymentHistoryTableProps {
  items: readonly PaymentView[];
  botNames: Readonly<Record<string, string>>;
  linkedRefund: { refundId: string; paymentIds: string[] } | null;
  onRefundCanceled: (refundId: string) => void;
}

const COLUMN_COUNT = 8;

function RefundCancelButton({
  refundId,
  onCanceled,
}: {
  refundId: string;
  onCanceled: PaymentHistoryTableProps['onRefundCanceled'];
}) {
  const memberId = useAuth().me?.id;
  const [canCancel, setCanCancel] = useState(false);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    void refundApi.get(refundId).then(
      (refund) => {
        if (active) setCanCancel(hasAction(refund.allowedActions, 'CANCEL'));
      },
      () => {},
    );
    return () => {
      active = false;
    };
  }, [refundId]);

  const cancel = async () => {
    setPending(true);
    setError(null);
    try {
      const refund = await refundApi.cancel(refundId);
      if (memberId) rememberRefundLink(memberId, refund);
      onCanceled(refundId);
    } catch (cause) {
      if (cause instanceof ApiError && cause.status === 409) {
        setCanCancel(false);
        setError('이미 처리되어 취소할 수 없습니다.');
      } else {
        setError('환불 신청을 취소하지 못했습니다. 다시 시도해 주세요.');
      }
    } finally {
      setPending(false);
    }
  };

  return (
    <>
      {canCancel && (
        <SubmitButton
          type="button"
          className="button c11-refund-action"
          pending={pending}
          pendingText="취소 중…"
          onClick={() => void cancel()}
        >
          환불 취소
        </SubmitButton>
      )}
      {error && (
        <span className="c11-sub c11-refund-error" role="alert">
          {error}
        </span>
      )}
    </>
  );
}

function refundLink(paymentId: string): string {
  return `${generatePath(paths.C12, { refundId: 'new' })}?paymentId=${encodeURIComponent(paymentId)}`;
}

function RefundAction({ payment }: { payment: PaymentView }) {
  const memberId = useAuth().me?.id;
  const navigate = useNavigate();
  const [checked, setChecked] = useState<PaymentView | null>(null);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const current = checked ?? payment;
  const showRefundDetail =
    !current.refundEligible &&
    current.refundIneligibleReason === 'REFUND_REQUEST_BLOCKS_APPLICATION';

  const openRefund = async () => {
    setPending(true);
    setError(null);
    try {
      const detail = await paymentApi.get(payment.id);
      if (showRefundDetail) {
        let refundId = detail.refundRequestId;
        if (!refundId && memberId) {
          const rememberedId = readRefundLink(memberId, payment.id);
          if (rememberedId) {
            const refund = await refundApi
              .get(rememberedId)
              .catch((cause: unknown) => {
                if (
                  cause instanceof ApiError &&
                  [403, 404].includes(cause.status)
                )
                  return null;
                throw cause;
              });
            if (
              refund &&
              !['CANCELED', 'WITHDRAWN'].includes(refund.status) &&
              refund.items.some((item) => item.paymentId === payment.id)
            ) {
              refundId = refund.id;
            }
          }
        }
        if (refundId) {
          void navigate(generatePath(paths.C12, { refundId }));
        } else {
          setError('요청을 찾을 수 없습니다.');
        }
      } else if (detail.refundEligible) {
        void navigate(refundLink(detail.id));
      } else {
        setChecked(detail);
      }
    } catch (cause) {
      setError(paymentDetailError(cause).message);
    } finally {
      setPending(false);
    }
  };

  if (!current.refundEligible && !showRefundDetail) {
    return (
      <span
        className="c11-sub"
        title={refundIneligibleMessage(current.refundIneligibleReason)}
      >
        {refundIneligibleSummary(current.refundIneligibleReason)}
      </span>
    );
  }

  return (
    <>
      <SubmitButton
        type="button"
        className={
          showRefundDetail
            ? 'button c11-refund-detail'
            : 'button c11-refund-action'
        }
        pending={pending}
        pendingText="확인 중…"
        onClick={() => void openRefund()}
      >
        {showRefundDetail ? '환불 상세' : '환불 신청'}
      </SubmitButton>
      {error && (
        <span className="c11-sub c11-refund-error" role="alert">
          {error}
        </span>
      )}
    </>
  );
}

function statusClass(status: string): string {
  switch (status) {
    case 'PAID':
      return 'c11-badge c11-badge--paid';
    case 'PARTIALLY_REFUNDED':
      return 'c11-badge c11-badge--partial';
    default:
      return 'c11-badge';
  }
}

function PaymentDetailContent({
  payment,
  botNames,
  submissionSiteNames,
}: {
  payment: PaymentView;
  botNames: Readonly<Record<string, string>>;
  submissionSiteNames: Readonly<Record<string, string>>;
}) {
  const botName =
    botNames[payment.botId] && botNames[payment.botId] !== '—'
      ? botNames[payment.botId]
      : botLabel(payment.botId, submissionSiteNames);
  const issued = payment.botId in botNames;
  return (
    <div className="c11-detail-panel">
      <dl className="c11-detail">
        <div>
          <dt>결제 번호</dt>
          <dd>#{payment.id}</dd>
        </div>
        <div>
          <dt>주문 번호</dt>
          <dd>#{payment.orderId}</dd>
        </div>
        <div>
          <dt>사이트명</dt>
          <dd>
            {payment.kind !== 'TOKEN' && issued && botName !== '—' ? (
              <Link to={generatePath(paths.C07, { botId: payment.botId })}>
                {botName}
              </Link>
            ) : (
              botName
            )}
          </dd>
        </div>
        <div>
          <dt>결제 일시</dt>
          <dd>{formatDateTime(payment.paidAt)}</dd>
        </div>
        <div>
          <dt>결제 금액</dt>
          <dd>{formatAmount(payment.amount, payment.currency)}</dd>
        </div>
      </dl>
    </div>
  );
}

export function PaymentHistoryTable({
  items,
  botNames,
  linkedRefund,
  onRefundCanceled,
}: PaymentHistoryTableProps) {
  const [submissionSiteNames, setSubmissionSiteNames] = useState<
    Record<string, string>
  >({});
  useEffect(() => {
    const missing = new Set(
      items
        .filter(({ botId }) => !botNames[botId] || botNames[botId] === '—')
        .map(({ botId }) => botId),
    );
    if (missing.size === 0) return;
    let active = true;
    void loadSubmissionSiteNames(missing, () => active).then(
      (names) => {
        if (active) setSubmissionSiteNames(names);
      },
      () => {},
    );
    return () => {
      active = false;
    };
  }, [items, botNames]);

  const [openIds, setOpenIds] = useState<ReadonlySet<string>>(new Set());

  const toggle = (id: string) =>
    setOpenIds((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });

  return (
    <>
      <table className="c11-table">
        <caption className="c11-caption">결제 및 환불 내역</caption>
        <thead>
          <tr>
            <th scope="col">결제 ID</th>
            <th scope="col">상품명</th>
            <th scope="col">사이트명</th>
            <th scope="col">결제 금액</th>
            <th scope="col">상태</th>
            <th scope="col">결제 일시</th>
            <th scope="col">환불</th>
            <th scope="col">결제 상세</th>
          </tr>
        </thead>
        <tbody>
          {items.map((payment) => {
            const refundId =
              payment.refundRequestId ??
              (linkedRefund?.paymentIds?.includes(payment.id)
                ? linkedRefund.refundId
                : null);
            const kind = paymentKindLabel(payment.kind);
            const siteName =
              botLabel(payment.botId, botNames) === '—'
                ? botLabel(payment.botId, submissionSiteNames)
                : botNames[payment.botId];
            const open = openIds.has(payment.id);
            const detailId = `c11-detail-${payment.id}`;
            return (
              <Fragment key={payment.id}>
                <tr className="c11-row">
                  <td data-label="결제 ID">{payment.id}</td>
                  <td data-label="상품명">
                    {payment.productName || kind}
                    {payment.productName &&
                      payment.productName.trim() !== kind && (
                        <span className="c11-sub">{kind}</span>
                      )}
                  </td>
                  <td data-label="사이트명" className="c11-site">
                    <div
                      className="o03-quote-reason-scroll c11-site-scroll"
                      tabIndex={siteName === '—' ? undefined : 0}
                    >
                      <span>{siteName}</span>
                    </div>
                  </td>
                  <td data-label="결제 금액">
                    {formatAmount(payment.amount, payment.currency)}
                  </td>
                  <td data-label="상태">
                    <span className={statusClass(payment.status)}>
                      {paymentStatusLabel(payment.status)}
                    </span>
                  </td>
                  <td data-label="결제 일시">
                    {formatDateTime(payment.paidAt)}
                  </td>
                  <td data-label="환불">
                    <div className="c11-refund">
                      {payment.refundedAmount > 0 ? (
                        <span className="c11-refunded-amount">
                          {formatAmount(
                            payment.refundedAmount,
                            payment.currency,
                          )}{' '}
                          환불
                        </span>
                      ) : (
                        (!refundId || payment.refundEligible) && (
                          <RefundAction payment={payment} />
                        )
                      )}
                      {/* 반려된 뒤에는 다시 신청할 수 있으므로 신청 버튼과 이전 신청 링크를 같이 보여줌 */}
                      {refundId && (
                        <div className="c11-refund-links">
                          <Link
                            className="button c11-refund-detail"
                            to={generatePath(paths.C12, {
                              refundId,
                            })}
                          >
                            {payment.refundEligible &&
                            payment.refundedAmount === 0
                              ? '이전 신청 보기'
                              : '환불 상세'}
                          </Link>
                          <RefundCancelButton
                            key={refundId}
                            refundId={refundId}
                            onCanceled={onRefundCanceled}
                          />
                        </div>
                      )}
                    </div>
                  </td>
                  <td data-label="결제 상세">
                    <button
                      type="button"
                      className="button c11-toggle"
                      aria-expanded={open}
                      aria-controls={open ? detailId : undefined}
                      onClick={() => toggle(payment.id)}
                    >
                      {open ? '상세 닫기' : '상세 보기'}
                    </button>
                  </td>
                </tr>
                {open && (
                  <tr className="c11-detail-row">
                    <td colSpan={COLUMN_COUNT} id={detailId}>
                      <PaymentDetail
                        paymentId={payment.id}
                        botNames={botNames}
                        submissionSiteNames={submissionSiteNames}
                      />
                    </td>
                  </tr>
                )}
              </Fragment>
            );
          })}
        </tbody>
      </table>
    </>
  );
}

type DetailState =
  | { status: 'loading' }
  | { status: 'error'; message: string; retryable: boolean }
  | { status: 'ready'; payment: PaymentView };

function paymentDetailError(
  error: unknown,
): Extract<DetailState, { status: 'error' }> {
  const notFound = error instanceof ApiError && error.status === 404;
  return {
    status: 'error',
    message: notFound
      ? '결제 내역을 찾을 수 없습니다.'
      : '결제 상세를 불러오지 못했습니다.',
    retryable: !notFound,
  };
}

function PaymentDetail({
  paymentId,
  botNames,
  submissionSiteNames,
}: {
  paymentId: string;
  botNames: PaymentHistoryTableProps['botNames'];
  submissionSiteNames: PaymentHistoryTableProps['botNames'];
}) {
  const [state, setState] = useState<DetailState>({ status: 'loading' });
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let active = true;
    void paymentApi.get(paymentId).then(
      (payment) => {
        if (active) setState({ status: 'ready', payment });
      },
      (error: unknown) => {
        if (active) setState(paymentDetailError(error));
      },
    );
    return () => {
      active = false;
    };
  }, [paymentId, attempt]);

  const retry = () => {
    setState({ status: 'loading' });
    setAttempt((previous) => previous + 1);
  };

  if (state.status === 'loading') {
    return <LoadingView message="결제 상세를 불러오는 중입니다…" />;
  }
  if (state.status === 'error') {
    return (
      <ErrorView
        message={state.message}
        onRetry={state.retryable ? retry : undefined}
      />
    );
  }

  return (
    <PaymentDetailContent
      payment={state.payment}
      botNames={botNames}
      submissionSiteNames={submissionSiteNames}
    />
  );
}
