// O09 환불 상세 (#31, F-REF-002, API-07-03·05·06)
// 버튼은 서버가 준 allowedActions에 있는 것만 보여 줌 (화면이 상태를 따로 판단하지 않음)
// 승인·반려 성공 시 서버가 돌려준 최신 RefundView로 바로 교체
// 409(이미 다른 운영자가 처리 등)면 안내 후 최신 상태를 다시 불러옴
// 스타일: 화면 전용 CSS 없이 공통(index.css)만 사용
import { useEffect, useState, type FormEvent } from 'react';
import { Link, useParams } from 'react-router';
import { paths } from '../../app/router/paths';
import { ApiError } from '../../shared/api/ApiError';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { SubmitButton } from '../../shared/ui/SubmitButton';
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

type PageState =
  | { status: 'loading' }
  | { status: 'error'; message: string }
  | { status: 'ready'; refund: RefundView };

type Pending = 'none' | 'approve' | 'reject' | 'retry';

const REASON_MAX = 1000;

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
      '승인했습니다. 실제 환불은 다음 단계에서 처리됩니다.',
    );

  const reject = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const reason = rejectReason.trim();
    if (!reason) {
      setActionError('반려 사유를 입력해 주세요.');
      return;
    }
    void runAction(
      'reject',
      () => refundApi.reject(refundId, reason),
      '반려했습니다. 고객에게 반려 사유가 안내됩니다.',
    );
  };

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

  return (
    <section>
      <header>
        <h1>환불 상세</h1>
        <p>
          <Link className="button" to={paths.O08}>
            목록으로
          </Link>
        </p>
      </header>

      {notice && <p role="status">{notice}</p>}
      {actionError && <p role="alert">{actionError}</p>}

      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView message={state.message} onRetry={reload} />
      )}
      {state.status === 'ready' && (
        <>
          <h2>요청 정보</h2>
          <dl>
            <dt>상태</dt>
            <dd>{statusLabel(state.refund.status)}</dd>
            <dt>유형</dt>
            <dd>{kindLabel(state.refund.kind)}</dd>
            <dt>신청일</dt>
            <dd>{formatDateTime(state.refund.requestedAt)}</dd>
            <dt>챗봇 ID</dt>
            <dd>{state.refund.botId}</dd>
            <dt>사유</dt>
            <dd>{state.refund.reason}</dd>
            <dt>예상 금액</dt>
            <dd>{formatWon(state.refund.estimatedAmount)}</dd>
            <dt>확정 금액</dt>
            <dd>
              {state.refund.finalAmount === null
                ? '-'
                : formatWon(state.refund.finalAmount)}
            </dd>
            <dt>환불 실행 시작</dt>
            <dd>{formatDateTime(state.refund.pgStartedAt)}</dd>
          </dl>

          {state.refund.kind === 'INITIAL' &&
            state.refund.pgStartedAt === null && (
              <p>
                토큰 충전 결제는 사용한 토큰도 포함해 환불합니다. 금액은 환불을
                실행할 때 다시 확인하므로 예정 금액과 달라질 수 있습니다.
              </p>
            )}
          {state.refund.settlementHold && (
            <p role="status">
              처리 중인 질문의 토큰이 정리되는 대로 환불을 진행합니다.
            </p>
          )}

          <h2>환불 대상 결제</h2>
          {state.refund.items.length === 0 ? (
            <EmptyView message="환불 대상 결제가 없습니다." />
          ) : (
            <table>
              <thead>
                <tr>
                  <th scope="col">결제 ID</th>
                  <th scope="col">금액</th>
                  <th scope="col">상태</th>
                  {state.refund.items.some((item) => item.retryable) && (
                    <th scope="col">처리</th>
                  )}
                </tr>
              </thead>
              <tbody>
                {state.refund.items.map((item) => (
                  <tr key={item.id}>
                    <td>{item.paymentId}</td>
                    <td>{formatWon(item.amount)}</td>
                    <td>{itemStatusLabel(item.status)}</td>
                    {state.refund.items.some((i) => i.retryable) && (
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
          )}

          {hasAction(state.refund.allowedActions, 'APPROVE') && (
            <>
              <h2>승인</h2>
              {state.refund.kind === 'INITIAL' &&
                hasAction(state.refund.allowedActions, 'REJECT') && (
                  <p>
                    운영자 귀책으로 서비스를 제공하지 못한 경우에만 승인해
                    주세요. 제작비와 토큰 충전 결제를 사용분까지 모두 환불하고,
                    완료되면 챗봇이 종료됩니다. 단순 변심 등 고객 사유는
                    반려합니다.
                  </p>
                )}
              <p>
                승인하면 승인 기록이 먼저 남고, 실제 환불(결제 취소)은 다음
                단계에서 처리됩니다.
              </p>
              <p>
                <SubmitButton
                  type="button"
                  pending={pending === 'approve'}
                  disabled={pending !== 'none'}
                  pendingText="승인 중…"
                  onClick={approve}
                >
                  승인
                </SubmitButton>
              </p>
            </>
          )}

          {hasAction(state.refund.allowedActions, 'REJECT') && (
            <form onSubmit={reject}>
              <h2>반려</h2>
              <p>
                <label>
                  반려 사유 (고객에게 안내됩니다, 최대 {REASON_MAX}자)
                  <br />
                  <textarea
                    value={rejectReason}
                    maxLength={REASON_MAX}
                    rows={4}
                    required
                    onChange={(e) => setRejectReason(e.target.value)}
                  />
                </label>
              </p>
              <p>
                <SubmitButton
                  className="button"
                  pending={pending === 'reject'}
                  disabled={pending !== 'none'}
                  pendingText="반려 중…"
                >
                  반려
                </SubmitButton>
              </p>
            </form>
          )}
        </>
      )}
    </section>
  );
}
