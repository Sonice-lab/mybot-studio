// C12 환불 신청·상세·취소 (#31, F-REF-001·002, API-07-01·03·04)
// 주소: /app/refunds/new?paymentId=… → 신청 폼, /app/refunds/{refundId} → 상세 (paths.ts 변경 없이 C12 주소를 같이 씀)
// 버튼은 서버가 준 allowedActions의 CANCEL만 보고 그림 (화면이 상태로 판단하지 않음)
// 스타일: 공통 화면 모양(shared/ui/screen.css)
import { useEffect, useState } from 'react';
import { Link, useLocation, useParams, useSearchParams } from 'react-router';
import { paths } from '../../app/router/paths';
import { useAuth } from '../../app/providers/useAuth';
import { ApiError } from '../../shared/api/ApiError';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { JobDetailStatusBadge } from '../../features/production/JobDetailStatusBadge';
import { chatbotApi } from '../../features/chatbot/chatbotApi';
import {
  paymentApi,
  type PaymentView,
} from '../../features/payment/paymentApi';
import { formatAmount } from '../../features/payment/paymentFormat';
import { loadSubmissionSiteNames } from '../../features/payment/paymentSiteNames';
import { RefundApplyForm } from '../../features/refund/RefundApplyForm';
import { refundApi } from '../../features/refund/refundApi';
import { rememberRefundLink } from '../../features/refund/refundLinkSession';
import {
  formatDateTime,
  formatWon,
  hasAction,
  kindLabel,
  statusLabel,
} from '../../features/refund/refundFormat';
import type { RefundView } from '../../features/refund/types';
import '../../shared/ui/screen.css';
import '../../features/production/jobDetail.css';
import '../../features/refund/refundPage.css';

// C11의 "환불 신청" 버튼이 이 값으로 들어옴 (#39에서 연결)
const NEW_REFUND = 'new';

// 아직 끝나지 않은 상태 (금액이 바뀔 수 있다는 안내는 이때만)
const ACTIVE_STATUSES: readonly string[] = ['REQUESTED', 'APPROVED'];

type PageState =
  | { status: 'loading' }
  | { status: 'error'; message: string }
  | { status: 'ready'; refund: RefundView };

function toLoadMessage(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 404) return '환불 요청을 찾을 수 없습니다.';
    return error.message;
  }
  return '환불 요청을 불러오지 못했습니다.';
}

// 훅은 조건에 따라 부를 수 없으므로, 여기서는 어느 화면을 보여 줄지만 고름
export function C12RefundPage() {
  const { refundId = '' } = useParams();
  const [searchParams] = useSearchParams();

  if (refundId === NEW_REFUND) {
    return <RefundApplyForm paymentId={searchParams.get('paymentId') ?? ''} />;
  }
  return <RefundDetail refundId={refundId} />;
}

function RefundDetail({ refundId }: { refundId: string }) {
  const memberId = useAuth().me?.id;
  const location = useLocation();
  const [state, setState] = useState<PageState>({ status: 'loading' });
  const [reloadKey, setReloadKey] = useState(0);
  const [pending, setPending] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);
  // 신청 직후 이동해 왔으면 신청 폼이 넘긴 안내를 처음에 보여 줌
  const [notice, setNotice] = useState<string | null>(
    (location.state as { notice?: string } | null)?.notice ?? null,
  );

  // 다른 환불로 이동하면 늦게 온 옛 응답은 버림
  useEffect(() => {
    let cancelled = false;
    void (async () => {
      try {
        const refund = await refundApi.get(refundId);
        if (!cancelled) setState({ status: 'ready', refund });
      } catch (error) {
        if (!cancelled)
          setState({ status: 'error', message: toLoadMessage(error) });
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [refundId, reloadKey]);

  const reload = () => {
    setState({ status: 'loading' });
    setReloadKey((key) => key + 1);
  };

  // 성공하면 응답으로 교체(버튼이 저절로 사라짐), 409면 이미 처리된 것이므로 최신 상태 다시 조회
  const cancelRefund = async () => {
    setPending(true);
    setActionError(null);
    setNotice(null);
    try {
      const refund = await refundApi.cancel(refundId);
      setState({ status: 'ready', refund });
      setNotice('환불 신청을 취소했습니다.');
    } catch (error) {
      if (error instanceof ApiError && error.status === 409) {
        setActionError(
          '이미 처리되어 취소할 수 없습니다. 최신 상태를 다시 불러왔습니다.',
        );
        reload();
      } else {
        setActionError(
          error instanceof ApiError ? error.message : '취소하지 못했습니다.',
        );
      }
    } finally {
      setPending(false);
    }
  };

  const refund = state.status === 'ready' ? state.refund : null;
  useEffect(() => {
    if (memberId && refund) rememberRefundLink(memberId, refund);
  }, [memberId, refund]);
  const isGeneralToken = refund?.kind === 'GENERAL_TOKEN';
  const paymentIds = [...new Set(refund?.items.map((item) => item.paymentId))];

  return (
    <section className="screen c12-refund">
      <header className="screen__header">
        <h1>환불 상세</h1>
        <p className="screen__actions">
          <Link
            className="button"
            to={paths.C11}
            state={
              refund && !['CANCELED', 'WITHDRAWN'].includes(refund.status)
                ? {
                    refundId: refund.id,
                    paymentIds: refund.items.map((item) => item.paymentId),
                  }
                : undefined
            }
          >
            결제 내역
          </Link>
          <Link className="button c12-refund__primary" to={paths.C01}>
            내 챗봇
          </Link>
        </p>
      </header>

      {notice && (
        <p className="screen-status c12-detail__notice" role="status">
          {notice}
        </p>
      )}
      {actionError && (
        <p className="screen-alert" role="alert">
          {actionError}
        </p>
      )}

      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView message={state.message} onRetry={reload} />
      )}
      {refund && (
        <>
          <div className="screen-card c12-refund__card">
            <dl className="c12-detail__facts">
              <div>
                <dt>상태</dt>
                <dd>
                  <JobDetailStatusBadge
                    status={refund.status}
                    tone={refund.status === 'COMPLETED' ? 'on' : undefined}
                  >
                    {statusLabel(refund.status)}
                  </JobDetailStatusBadge>
                </dd>
              </div>
              <div>
                <dt>환불 유형</dt>
                <dd>{kindLabel(refund.kind)}</dd>
              </div>
              <div>
                <dt>신청 일시</dt>
                <dd>{formatDateTime(refund.requestedAt)}</dd>
              </div>
              <div>
                <dt>환불 예정 금액</dt>
                <dd>{formatWon(refund.estimatedAmount)}</dd>
              </div>
              <div>
                <dt>환불 확정 금액</dt>
                <dd>
                  {refund.finalAmount === null
                    ? '-'
                    : formatWon(refund.finalAmount)}
                </dd>
              </div>
              <div className="c12-detail__reason">
                <dt>신청 사유</dt>
                <dd>{refund.reason}</dd>
              </div>
            </dl>

            {refund.kind === 'INITIAL' &&
              ACTIVE_STATUSES.includes(refund.status) &&
              refund.pgStartedAt === null && (
                <p className="screen-status" role="note">
                  최초 챗봇 제작 환불에는 해당 챗봇에 유료로 충전한 토큰 결제도
                  포함됩니다. 이미 사용한 토큰도 환불 대상이며,{' '}
                  <strong>
                    실제 환불 금액은 예정 금액과 달라질 수 있습니다.
                  </strong>
                </p>
              )}
            {refund.settlementHold && (
              <p className="screen-status" role="status">
                처리 중인 질문의 토큰이 정리되는 대로 환불을 진행합니다.
              </p>
            )}
            {/* 일반 토큰 환불은 실패하면 재시도 대신 잠금을 풀고 고객이 다시 신청하는 설계 */}
            {isGeneralToken && refund.status === 'FAILED' && (
              <p className="screen-status" role="status">
                환불하지 못했습니다. 이 충전 건의 토큰은 다시 사용할 수 있고,
                환불은 다시 신청할 수 있어요.{' '}
                <Link to={paths.C11}>결제 내역에서 다시 신청하기</Link>
              </p>
            )}
          </div>

          {paymentIds.length > 0 && (
            <RelatedPayments
              key={refund.botId}
              botId={refund.botId}
              paymentIds={paymentIds}
            />
          )}

          {hasAction(refund.allowedActions, 'CANCEL') && (
            <div className="screen-card c12-refund__card">
              <p className="screen-status" role="note">
                운영자가 승인하기 전까지 신청을 취소할 수 있습니다.{' '}
                {isGeneralToken
                  ? '취소하면 이 충전 건의 토큰을 다시 사용할 수 있습니다.'
                  : '취소하면 챗봇 답변과 토큰 충전을 다시 이용할 수 있습니다.'}
              </p>
              <div className="screen__actions c12-refund__actions">
                <SubmitButton
                  type="button"
                  className="button c12-refund__primary"
                  pending={pending}
                  pendingText="취소 중…"
                  onClick={() => void cancelRefund()}
                >
                  환불 신청 취소
                </SubmitButton>
              </div>
            </div>
          )}
        </>
      )}
    </section>
  );
}

function RelatedPayments({
  botId,
  paymentIds,
}: {
  botId: string;
  paymentIds: string[];
}) {
  const [siteName, setSiteName] = useState('—');

  useEffect(() => {
    let active = true;
    void (async () => {
      const bot = await chatbotApi.get(botId).catch(() => null);
      if (!active) return;
      const name = bot?.siteName?.trim();
      if (name) {
        setSiteName(name);
        return;
      }
      const names = await loadSubmissionSiteNames(
        new Set([botId]),
        () => active,
      ).catch(() => null);
      if (active) setSiteName(names?.[botId] ?? '—');
    })();
    return () => {
      active = false;
    };
  }, [botId]);

  return (
    <section className="screen-card c12-refund__card">
      <h2>결제 정보</h2>
      {paymentIds.map((paymentId) => (
        <RelatedPayment
          key={paymentId}
          paymentId={paymentId}
          siteName={siteName}
        />
      ))}
    </section>
  );
}

function RelatedPayment({
  paymentId,
  siteName,
}: {
  paymentId: string;
  siteName: string;
}) {
  const [payment, setPayment] = useState<PaymentView | null>();

  useEffect(() => {
    let active = true;
    void paymentApi.get(paymentId).then(
      (detail) => {
        if (active) setPayment(detail);
      },
      () => {
        if (active) setPayment(null);
      },
    );
    return () => {
      active = false;
    };
  }, [paymentId]);

  return (
    <dl className="c12-detail__facts c12-detail__payment">
      <div>
        <dt>결제 ID</dt>
        <dd>{paymentId}</dd>
      </div>
      {payment ? (
        <>
          <div>
            <dt>상품명</dt>
            <dd>{payment.productName}</dd>
          </div>
          <div>
            <dt>사이트명</dt>
            <dd>{siteName}</dd>
          </div>
          <div>
            <dt>결제 일시</dt>
            <dd>{formatDateTime(payment.paidAt)}</dd>
          </div>
          <div>
            <dt>결제 금액</dt>
            <dd>{formatAmount(payment.amount, payment.currency)}</dd>
          </div>
        </>
      ) : (
        <div>
          <dt>결제 상세</dt>
          <dd
            className="screen-note"
            role={payment === null ? 'alert' : 'status'}
          >
            {payment === null ? '결제 정보를 불러오지 못했습니다.' : '조회 중…'}
          </dd>
        </div>
      )}
    </dl>
  );
}
