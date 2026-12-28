// O09 환불 상세 (#31, F-REF-002, API-07-03·05·06)
// 버튼은 서버가 준 allowedActions에 있는 것만 보여 줌 (화면이 상태를 따로 판단하지 않음)
// 승인·반려 성공 시 서버가 돌려준 최신 RefundView로 바로 교체
// 409(이미 다른 운영자가 처리 등)면 안내 후 최신 상태를 다시 불러옴
// 승인 뒤 실행을 기다리는 동안은 몇 초마다 다시 불러와 결과를 바로 보여 줌
// 스타일: 공통 화면 모양(shared/ui/screen.css)
import { useEffect, useRef, useState, type FormEvent } from 'react';
import { Link, useParams } from 'react-router';
import { paths } from '../../app/router/paths';
import { ReviewConfirmDialog } from '../../features/production/ReviewConfirmDialog';
import '../../features/production/submissionReview.css';
import { ApiError } from '../../shared/api/ApiError';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { useRefundPaymentInfo } from '../../features/refund/useRefundPaymentInfo';
import { refundApi } from '../../features/refund/refundApi';
import {
  formatDateTime,
  formatWon,
  hasAction,
  itemStatusLabel,
  kindLabel,
  statusLabel,
} from '../../features/refund/refundFormat';
import type { RefundView } from '../../features/refund/types';
import '../../shared/ui/screen.css';

type PageState =
  | { status: 'loading' }
  | { status: 'error'; message: string }
  | { status: 'ready'; refund: RefundView };

type Pending = 'none' | 'approve' | 'reject' | 'retry';

const REASON_MAX = 1000;

// 실행을 기다리거나 진행 중인 상태: 3초마다 다시 불러옴 (최대 2분, 그 뒤에는 새로고침)
const POLL_STATUSES: readonly string[] = ['APPROVED', 'PROCESSING', 'UNKNOWN'];
const POLL_INTERVAL_MS = 3000;
const POLL_LIMIT = 40;
// 승인 뒤 1분(3초 × 20번)이 지나도 시작되지 않으면 지연 안내 (정상이면 10초 안에 시작)
const START_DELAY_COUNT = 20;
// 승인 전 상태 (금액이 바뀔 수 있다는 안내는 이때만)
const ACTIVE_STATUSES: readonly string[] = ['REQUESTED', 'APPROVED'];
// 반려·취소·철회로 끝나 결제사 환불을 하지 않은 상태: 항목 상태 "대기" 대신 "-"
const CLOSED_WITHOUT_PG: readonly string[] = [
  'REJECTED',
  'CANCELED',
  'WITHDRAWN',
];

function toLoadMessage(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 404) return '환불 요청을 찾을 수 없습니다.';
    return error.message;
  }
  return '환불 요청을 불러오지 못했습니다.';
}

function toActionMessage(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 409) {
      return '이미 처리되었거나 지금은 처리할 수 없는 상태입니다. 최신 상태를 다시 불러왔습니다.';
    }
    return error.message; // 400 사유 검증 등은 서버 문구
  }
  return '처리하지 못했습니다. 잠시 후 다시 시도해 주세요.';
}

export function O09RefundDetailPage() {
  const { refundId = '' } = useParams();
  const [state, setState] = useState<PageState>({ status: 'loading' });
  const [reloadKey, setReloadKey] = useState(0);
  const [pending, setPending] = useState<Pending>('none');
  const [actionError, setActionError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [rejectReason, setRejectReason] = useState('');
  const [rejectAttempted, setRejectAttempted] = useState(false);
  const approveDialog = useRef<HTMLDialogElement>(null);
  const rejectDialog = useRef<HTMLDialogElement>(null);
  const reasonRef = useRef<HTMLTextAreaElement>(null);
  const reasonMissing = rejectAttempted && !rejectReason.trim();
  const [delayedRefundId, setDelayedRefundId] = useState<string | null>(null);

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

  // 상태가 바뀌면 멈춤 (의존값이 상태 문자열이라 같은 상태로 다시 받아도 타이머를 새로 만들지 않음)
  const pollStatus = state.status === 'ready' ? state.refund.status : null;
  useEffect(() => {
    if (!pollStatus || !POLL_STATUSES.includes(pollStatus)) return;
    let cancelled = false;
    let count = 0;
    const timer = window.setInterval(() => {
      count += 1;
      if (count > POLL_LIMIT) {
        window.clearInterval(timer);
        return;
      }
      if (count === START_DELAY_COUNT && pollStatus === 'APPROVED') {
        setDelayedRefundId(refundId);
      }
      refundApi.get(refundId).then(
        (refund) => {
          if (!cancelled) setState({ status: 'ready', refund });
        },
        () => {
          // 한 번 실패는 다음 주기에 다시 시도
        },
      );
    }, POLL_INTERVAL_MS);
    return () => {
      cancelled = true;
      window.clearInterval(timer);
    };
  }, [refundId, pollStatus]);

  // 승인·반려 공통: 성공하면 응답으로 교체, 409면 최신 상태 다시 불러오기
  const runAction = async (
    kind: Exclude<Pending, 'none'>,
    call: () => Promise<RefundView>,
    successNotice: string,
  ) => {
    setPending(kind);
    setActionError(null);
    setNotice(null);
    try {
      const refund = await call();
      setState({ status: 'ready', refund });
      setNotice(successNotice);
      setRejectAttempted(false);
      setRejectReason('');
    } catch (error) {
      setActionError(toActionMessage(error));
      if (error instanceof ApiError && error.status === 409) reload();
    } finally {
      setPending('none');
    }
  };

  const approve = () =>
    void runAction(
      'approve',
      () => refundApi.approve(refundId),
      '승인했습니다. 10초 안에 결제사 환불이 자동으로 진행되고, 이 화면에 결과가 표시됩니다.',
    );

  const openRejectDialog = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!rejectReason.trim()) {
      setRejectAttempted(true);
      reasonRef.current?.focus();
      return;
    }
    rejectDialog.current?.showModal();
  };

  const reject = () =>
    runAction(
      'reject',
      () => refundApi.reject(refundId, rejectReason.trim()),
      '반려했습니다. 고객에게 반려 사유가 안내됩니다.',
    );

  // 재시도 결과별 안내 (#69): 불명은 다시 누르지 말고 대조를 기다림 (돈이 두 번 나갈 수 있음)
  const retryNotice = (status: string) => {
    if (status === 'SUCCEEDED') return '재시도한 항목이 환불되었습니다.';
    if (status === 'FAILED')
      return '이번에도 환불에 실패했습니다. 잠시 후 다시 시도해 주세요.';
    return '결제사 결과를 아직 확인하지 못했습니다. 자동 대조 후 정리됩니다.';
  };

  const retry = async (itemId: string) => {
    setPending('retry');
    setActionError(null);
    setNotice(null);
    try {
      const item = await refundApi.retryItem(itemId);
      setNotice(retryNotice(item.status));
      reload();
    } catch (error) {
      setActionError(toActionMessage(error));
      if (error instanceof ApiError && error.status === 409) reload();
    } finally {
      setPending('none');
    }
  };

  const refund = state.status === 'ready' ? state.refund : null;
  const paymentInfo = useRefundPaymentInfo(refund);
  const showRetry = refund?.items.some((item) => item.retryable) ?? false;
  // 제작비 환불을 아직 실행하기 전 (금액·대상 결제가 확정되지 않은 때)
  const beforeInitialExecution =
    refund !== null &&
    refund.kind === 'INITIAL' &&
    ACTIVE_STATUSES.includes(refund.status) &&
    refund.pgStartedAt === null;

  return (
    <section className="screen o09">
      <header className="screen__header">
        <h1>환불 상세</h1>
        <p className="screen__actions">
          <Link className="button" to={paths.O08}>
            목록으로
          </Link>
        </p>
      </header>

      {notice && (
        <p className="screen-status" role="status">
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
          <div className="screen-card">
            <h2>요청 정보</h2>
            <dl className="screen-dl">
              <dt>상태</dt>
              <dd>
                <span className="refund-badge" data-status={refund.status}>
                  {statusLabel(refund.status)}
                </span>
              </dd>
              <dt>유형</dt>
              <dd>{kindLabel(refund.kind)}</dd>
              <dt>신청일</dt>
              <dd>{formatDateTime(refund.requestedAt)}</dd>
              <dt>챗봇 ID</dt>
              <dd>{refund.botId}</dd>
              <dt>신청 사유</dt>
              <dd>{refund.reason}</dd>
              <dt>예상 금액</dt>
              <dd>{formatWon(refund.estimatedAmount)}</dd>
              <dt>확정 금액</dt>
              <dd>
                {refund.finalAmount === null
                  ? '-'
                  : formatWon(refund.finalAmount)}
              </dd>
              <dt>환불 실행 시작</dt>
              <dd>{formatDateTime(refund.pgStartedAt)}</dd>
            </dl>

            {beforeInitialExecution && (
              <p className="screen-note">
                토큰 충전 결제는 사용한 토큰도 포함해 환불합니다. 금액은 환불을
                실행할 때 다시 확인하므로 예정 금액과 달라질 수 있습니다.
              </p>
            )}
            {refund.settlementHold && (
              <p className="screen-status" role="status">
                처리 중인 질문의 토큰이 정리되는 대로 환불을 진행합니다.
              </p>
            )}
            {refund.status === 'APPROVED' &&
              !refund.settlementHold &&
              delayedRefundId === refund.id && (
                <p className="screen-alert" role="alert">
                  승인한 환불이 1분 넘게 시작되지 않았습니다. 새로고침해도
                  그대로면 서버 로그를 확인해 주세요.
                </p>
              )}
            {/* 재시도 버튼이 없는 것은 설계대로: 실패하면 잠금을 풀고 고객이 다시 신청 */}
            {refund.kind === 'GENERAL_TOKEN' && refund.status === 'FAILED' && (
              <p className="screen-status" role="status">
                일반 토큰 환불은 실패하면 재시도하지 않고, 고객이 다시
                신청합니다. 이 충전 건의 토큰은 고객이 다시 사용할 수 있습니다.
              </p>
            )}
          </div>

          <div className="screen-card">
            <h2>환불 대상 결제</h2>
            {refund.items.length === 0 ? (
              <EmptyView message="환불 대상 결제가 없습니다." />
            ) : (
              <div className="screen-table-wrap">
                <table className="screen-table o09__payments">
                  <colgroup>
                    <col className="o09__payment-id" />
                    <col className="o09__pg-id" />
                    <col />
                    <col className="o09__amount" />
                    <col className="o09__status" />
                    {showRetry && <col className="o09__retry" />}
                  </colgroup>
                  <thead>
                    <tr>
                      <th scope="col">결제 ID</th>
                      <th scope="col">PG 결제 ID</th>
                      <th scope="col">사이트명</th>
                      <th scope="col">금액</th>
                      <th scope="col">상태</th>
                      {showRetry && <th scope="col">처리</th>}
                    </tr>
                  </thead>
                  <tbody>
                    {refund.items.map((item) => (
                      <tr key={item.id}>
                        <td>{item.paymentId}</td>
                        <td>
                          {paymentInfo
                            ? paymentInfo.payments.get(item.paymentId)?.pgPaymentId || '—'
                            : '조회 중…'}
                        </td>
                        <td className="o09__site-name">
                          {paymentInfo ? paymentInfo.siteName || '—' : '조회 중…'}
                        </td>
                        <td className="o09__amount">{formatWon(item.amount)}</td>
                        <td>
                          {CLOSED_WITHOUT_PG.includes(refund.status) &&
                          item.status === 'READY'
                            ? '-'
                            : itemStatusLabel(item.status)}
                        </td>
                        {showRetry && (
                          <td>
                            {item.retryable ? (
                              <SubmitButton
                                type="button"
                                pending={pending === 'retry'}
                                disabled={pending !== 'none'}
                                pendingText="재시도 중…"
                                onClick={() => void retry(item.id)}
                              >
                                재시도
                              </SubmitButton>
                            ) : (
                              '-'
                            )}
                          </td>
                        )}
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
            {/* 충전 결제는 실행할 때 항목에 추가되므로, 그 전에는 목록 합계가 예상 금액보다 작을 수 있음 */}
            {beforeInitialExecution && (
              <p className="screen-note">
                토큰 충전 결제가 있으면 환불을 실행할 때 이 목록에 추가됩니다.
                위의 예상 금액에는 이미 포함되어 있습니다.
              </p>
            )}
          </div>

          {hasAction(refund.allowedActions, 'APPROVE') && (
            <div className="screen-card">
              <h2>승인</h2>
              {refund.kind === 'INITIAL' &&
                hasAction(refund.allowedActions, 'REJECT') && (
                  <p>
                    운영자 귀책으로 서비스를 제공하지 못한 경우에만 승인해 주세요.
                    <br />
                    제작비와 토큰 충전 결제를 사용분까지 모두 환불하고,
                    완료되면 챗봇이 종료됩니다. 단순 변심 등 고객 사유는
                    반려합니다.
                  </p>
                )}
              <p className="screen-note">
                승인하면 10초 안에 결제사 환불이 자동으로 진행됩니다.
              </p>
              <p className="screen__actions">
                <SubmitButton
                  type="button"
                  pending={pending === 'approve'}
                  disabled={pending !== 'none'}
                  pendingText="승인 중…"
                  onClick={() => approveDialog.current?.showModal()}
                >
                  승인
                </SubmitButton>
              </p>
              <ReviewConfirmDialog
                dialog={approveDialog}
                title="환불을 승인하시겠습니까?"
                message={
                  <>
                    승인하면 10초 안에 결제사 환불이 자동으로 진행됩니다.
                    {refund.kind === 'INITIAL' && (
                      <>
                        <br />
                        환불이 완료되면 챗봇이 종료됩니다.
                      </>
                    )}
                  </>
                }
                confirmLabel="승인"
                onConfirm={approve}
              />
            </div>
          )}

          {hasAction(refund.allowedActions, 'REJECT') && (
            <form className="screen-card" onSubmit={openRejectDialog} noValidate>
              <h2>반려</h2>
              <div className="screen-field">
                <label htmlFor="o09-reject-reason">
                  반려 사유 (고객에게 안내됩니다)
                </label>
                <textarea
                  ref={reasonRef}
                  id="o09-reject-reason"
                  aria-invalid={reasonMissing || undefined}
                  aria-describedby={
                    reasonMissing ? 'o09-reject-error o09-reject-count' : 'o09-reject-count'
                  }
                  value={rejectReason}
                  maxLength={REASON_MAX}
                  rows={4}
                  required
                  onChange={(e) => setRejectReason(e.target.value)}
                />
                <div className="o09__reason-feedback">
                  {reasonMissing && (
                    <small id="o09-reject-error" className="screen-error" role="alert">
                      반려 사유를 입력해 주세요.
                    </small>
                  )}
                  <small id="o09-reject-count" className="screen-note">
                    {rejectReason.length.toLocaleString('ko-KR')} /{' '}
                    {REASON_MAX.toLocaleString('ko-KR')} 자
                  </small>
                </div>
              </div>
              <p className="screen__actions">
                <SubmitButton
                  className="button"
                  pending={pending === 'reject'}
                  disabled={pending !== 'none'}
                  pendingText="반려 중…"
                >
                  반려
                </SubmitButton>
              </p>
              <ReviewConfirmDialog
                dialog={rejectDialog}
                title="환불 신청을 반려하시겠습니까?"
                message="반려하면 입력한 반려 사유가 고객에게 안내됩니다."
                confirmLabel="반려"
                onConfirm={() => void reject()}
              />
            </form>
          )}
        </>
      )}
    </section>
  );
}
