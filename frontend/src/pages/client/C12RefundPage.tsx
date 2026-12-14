// C12 환불 상세·취소 (#31, F-REF-001·002, API-07-03·04)
// 신청 입력(API-07-01)은 결제 조회 계약이 정해지면 이 화면에 추가
// 버튼은 서버가 준 allowedActions의 CANCEL만 보고 그림 (화면이 상태로 판단하지 않음)
// 스타일: 화면 전용 CSS 없이 공통(index.css)만 사용
import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router';
import { paths } from '../../app/router/paths';
import { ApiError } from '../../shared/api/ApiError';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { refundApi } from '../../features/refund/refundApi';
import {
  formatDateTime,
  formatWon,
  hasAction,
  kindLabel,
  statusLabel,
} from '../../features/refund/refundFormat';
import type { RefundView } from '../../features/refund/types';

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

export function C12RefundPage() {
  const { refundId = '' } = useParams();
  const [state, setState] = useState<PageState>({ status: 'loading' });
  const [reloadKey, setReloadKey] = useState(0);
  const [pending, setPending] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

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

  return (
    <section>
      <header>
        <h1>환불 상세</h1>
        <p>
          <Link className="button" to={paths.C11}>
            결제 내역으로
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
          <dl>
            <dt>상태</dt>
            <dd>{statusLabel(state.refund.status)}</dd>
            <dt>유형</dt>
            <dd>{kindLabel(state.refund.kind)}</dd>
            <dt>신청일</dt>
            <dd>{formatDateTime(state.refund.requestedAt)}</dd>
            <dt>사유</dt>
            <dd>{state.refund.reason}</dd>
            <dt>환불 예정 금액</dt>
            <dd>{formatWon(state.refund.estimatedAmount)}</dd>
            <dt>환불 확정 금액</dt>
            <dd>
              {state.refund.finalAmount === null
                ? '-'
                : formatWon(state.refund.finalAmount)}
            </dd>
          </dl>

          {hasAction(state.refund.allowedActions, 'CANCEL') && (
            <>
              <p>운영자가 승인하기 전까지 신청을 취소할 수 있습니다.</p>
              <p>
                <SubmitButton
                  type="button"
                  pending={pending}
                  pendingText="취소 중…"
                  onClick={() => void cancelRefund()}
                >
                  환불 신청 취소
                </SubmitButton>
              </p>
            </>
          )}
        </>
      )}
    </section>
  );
}
