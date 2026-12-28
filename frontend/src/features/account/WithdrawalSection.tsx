// C16 탈퇴 영역 (#70, F-ACC-006, API-02-08·09)
// 회원정보 수정(P0)과 따로 불러서, 이 부분이 실패해도 수정 폼은 그대로 보임
import { useEffect, useRef, useState } from 'react';
import { generatePath, Link, useNavigate } from 'react-router';
import { useAuth } from '../../app/providers/useAuth';
import { paths } from '../../app/router/paths';
import { ApiError } from '../../shared/api/ApiError';
import { setLogoutReason } from '../../shared/api/logoutNotice';
import { withdrawalApi } from './withdrawalApi';
import type {
  ForfeitSummary,
  WithdrawalBlocker,
  WithdrawalEligibility,
} from './withdrawalTypes';

type State =
  | { status: 'loading' }
  | { status: 'error' }
  | { status: 'ready'; eligibility: WithdrawalEligibility };

// 어느 챗봇·결제 건인지 (같은 문장이 여러 줄 나와도 구분되게). 금액은 응답에 없어 결제 번호로 표시
function target(blocker: WithdrawalBlocker, refLabel: string): string {
  const bot = blocker.botId ? `챗봇 #${blocker.botId} · ` : '';
  return `[${bot}${refLabel} #${blocker.refId}] `;
}

// 막는 조건 한 줄: 이유 + 해결하러 갈 화면
function BlockerItem({ blocker }: { blocker: WithdrawalBlocker }) {
  switch (blocker.type) {
    case 'OPEN_REFUND':
      return (
        <li>
          {target(blocker, '환불')}진행 중인 환불이 있습니다.{' '}
          <Link to={generatePath(paths.C12, { refundId: blocker.refId })}>
            환불 상세 보기
          </Link>
        </li>
      );
    case 'REFUNDABLE_CHARGE':
      return (
        <li>
          {target(blocker, '결제')}사용하지 않은 충전 토큰이 있습니다. 환불을
          신청하거나 사용한 뒤 탈퇴할 수 있습니다.{' '}
          <Link
            to={`${generatePath(paths.C12, { refundId: 'new' })}?paymentId=${encodeURIComponent(blocker.refId)}`}
          >
            환불 신청하기
          </Link>
        </li>
      );
    case 'PENDING_CHARGE':
      return (
        <li>
          {target(blocker, '주문')}결과를 확인 중인 충전 결제가 있습니다. 결제
          결과가 확정된 뒤 탈퇴할 수 있습니다.{' '}
          <Link to={paths.C11}>결제 내역 보기</Link>
        </li>
      );
    case 'OPEN_JOB':
      return (
        <li>
          {target(blocker, '제작')}진행 중인 제작 업무가 있습니다.{' '}
          <Link to={paths.C03}>문의 보기</Link>
        </li>
      );
    case 'SETTLEMENT_PENDING':
      return (
        <li>
          {target(blocker, '결제')}환불이 끝난 챗봇에 정산되지 않은 충전 토큰이
          남아 있습니다. 운영자가 남은 금액을 정산한 뒤 탈퇴할 수 있습니다.{' '}
          <Link to={paths.C11}>결제 내역 보기</Link>
        </li>
      );
  }
}

function forfeitText({ basicTokens, paidTokens }: ForfeitSummary): string {
  const total = basicTokens + paidTokens;
  if (total === 0) return '탈퇴 시 포기하는 토큰은 없습니다.';
  return `탈퇴하면 남은 토큰 ${total.toLocaleString()}개(기본 ${basicTokens.toLocaleString()}개, 충전 ${paidTokens.toLocaleString()}개)가 환불 없이 사라집니다.`;
}

// 철회 불가 확인창: 남은 토큰 포기에 동의해야 버튼이 켜짐 (BR-ACC-02)
function WithdrawalDialog({
  eligibility,
  withdrawalRequested,
  submitting,
  error,
  onConfirm,
  onClose,
}: {
  eligibility: WithdrawalEligibility;
  withdrawalRequested: boolean;
  submitting: boolean;
  error: string | null;
  onConfirm: () => void;
  onClose: () => void;
}) {
  const dialogRef = useRef<HTMLDialogElement>(null);
  const cancelRef = useRef<HTMLButtonElement>(null);
  const [agreed, setAgreed] = useState(false);
  const blocked = eligibility.blockers.length > 0;

  useEffect(() => {
    const dialog = dialogRef.current;
    dialog?.showModal();
    cancelRef.current?.focus();
    return () => {
      if (dialog?.open) dialog.close();
    };
  }, []);

  return (
    <dialog
      ref={dialogRef}
      className="c16__withdrawal-dialog"
      aria-labelledby="withdrawal-dialog-title"
      onCancel={(event) => {
        event.preventDefault(); // Esc: 처리 중에는 닫지 않음
        if (!submitting) onClose();
      }}
    >
      <h2 id="withdrawal-dialog-title">
        {withdrawalRequested ? '탈퇴를 완료할까요?' : '탈퇴를 신청할까요?'}
      </h2>
      {!withdrawalRequested && (
        <p>
          <strong>신청 후에는 철회할 수 없습니다.</strong> 새 제작·교체·충전도 할 수 없게 됩니다.
        </p>
      )}
      {blocked ? (
        <p>
          아직 정리할 항목이 있어 지금은 신청만 접수됩니다.
          <br />
          항목이 정리된 뒤 다시 눌러 탈퇴를 완료해 주세요.
        </p>
      ) : (
        <p>탈퇴가 바로 완료되고, 모든 챗봇이 종료되며 로그아웃됩니다.</p>
      )}
      <p>{forfeitText(eligibility.forfeitSummary)}</p>
      <label>
        <input
          type="checkbox"
          checked={agreed}
          disabled={submitting}
          onChange={(event) => setAgreed(event.target.checked)}
        />{' '}
        {eligibility.forfeitSummary.basicTokens +
          eligibility.forfeitSummary.paidTokens >
        0
          ? '남은 토큰을 환불 없이 포기하는 데 동의합니다.'
          : '탈퇴에 동의합니다.'}
      </label>
      {error && <p role="alert">{error}</p>}
      <div className="screen__actions">
        <button
          ref={cancelRef}
          type="button"
          className="button"
          disabled={submitting}
          onClick={onClose}
        >
          취소
        </button>
        <button
          type="button"
          className="button button--primary"
          disabled={!agreed || submitting}
          onClick={onConfirm}
        >
          {submitting
            ? '처리 중…'
            : withdrawalRequested
              ? '탈퇴 완료'
              : '탈퇴 신청'}
        </button>
      </div>
    </dialog>
  );
}

export function WithdrawalSection({
  withdrawalRequested,
}: {
  withdrawalRequested: boolean;
}) {
  const { reloadMe, logout } = useAuth();
  const navigate = useNavigate();
  const [state, setState] = useState<State>({ status: 'loading' });
  const [reloadKey, setReloadKey] = useState(0);
  const [dialogOpen, setDialogOpen] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [dialogError, setDialogError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    void (async () => {
      try {
        const eligibility = await withdrawalApi.getEligibility();
        if (!cancelled) setState({ status: 'ready', eligibility });
      } catch {
        if (!cancelled) setState({ status: 'error' });
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [reloadKey]);

  function reloadEligibility() {
    setState({ status: 'loading' });
    setReloadKey((key) => key + 1);
  }

  async function withdraw() {
    setSubmitting(true);
    setDialogError(null);
    try {
      await withdrawalApi.withdraw();
      // 서버 세션은 이미 폐기됨 → 화면의 로그인 정보만 지우고 로그인 화면에서 완료 안내
      setLogoutReason('withdrawn');
      await logout();
      navigate(paths.P02, { replace: true });
    } catch (error) {
      if (error instanceof ApiError && error.code === 'WITHDRAWAL_BLOCKED') {
        // 신청은 접수됨 → 회원 상태(WITHDRAWAL_REQUESTED)와 막는 조건을 다시 불러옴
        setDialogOpen(false);
        setNotice(error.message);
        reloadEligibility();
        await reloadMe();
      } else {
        setDialogError(
          error instanceof ApiError
            ? error.message
            : '탈퇴를 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.',
        );
      }
    } finally {
      setSubmitting(false);
    }
  }

  const blockers = state.status === 'ready' ? state.eligibility.blockers : [];
  // 신청 후 막는 조건이 남아 있으면 눌러도 409뿐이라 꺼 둠. 신청 전에는 막는 조건이 있어도 신청 가능
  const canOpen =
    state.status === 'ready' && !(withdrawalRequested && blockers.length > 0);

  return (
    <section className="screen-card" aria-labelledby="withdrawal-title">
      <h2 id="withdrawal-title">회원 탈퇴</h2>
      <p>
        탈퇴를 신청하면 철회할 수 없습니다. 신청 후에는 새 제작·교체·충전을 할
        수 없고, 진행 중인 업무와 환불이 정리되면 모든 챗봇이 종료됩니다.
      </p>

      {withdrawalRequested && (
        <p className="screen-status" role="status">
          탈퇴가 신청된 상태입니다. 아래 조건이 정리되면 탈퇴를 완료할 수
          있습니다.
        </p>
      )}
      {notice && (
        <p className="screen-status" role="status">
          {notice}
        </p>
      )}

      {state.status === 'loading' && (
        <p role="status">탈퇴 조건을 확인하는 중…</p>
      )}

      {state.status === 'error' && (
        <p role="alert">
          탈퇴 조건을 불러오지 못했습니다.{' '}
          <button type="button" className="button" onClick={reloadEligibility}>
            다시 시도
          </button>
        </p>
      )}

      {state.status === 'ready' && (
        <>
          {blockers.length > 0 ? (
            <>
              <p>먼저 아래 항목을 정리해야 탈퇴할 수 있습니다.</p>
              <ul className="screen-list">
                {blockers.map((blocker) => (
                  <BlockerItem
                    key={`${blocker.type}-${blocker.refId}`}
                    blocker={blocker}
                  />
                ))}
              </ul>
            </>
          ) : (
            <p>탈퇴를 막는 항목이 없습니다.</p>
          )}
          <p>{forfeitText(state.eligibility.forfeitSummary)}</p>
          <p className="screen-note">
            환불할 수 있는 충전분(쓰지 않은 충전 건)은 포기 대상에서 제외됩니다.
            먼저 환불을 신청해 주세요.
          </p>
        </>
      )}

      <button
        type="button"
        className="button"
        disabled={!canOpen}
        onClick={() => {
          setDialogError(null);
          setDialogOpen(true);
        }}
      >
        {withdrawalRequested ? '탈퇴 완료' : '탈퇴 신청'}
      </button>

      {dialogOpen && state.status === 'ready' && (
        <WithdrawalDialog
          eligibility={state.eligibility}
          withdrawalRequested={withdrawalRequested}
          submitting={submitting}
          error={dialogError}
          onConfirm={() => void withdraw()}
          onClose={() => setDialogOpen(false)}
        />
      )}
    </section>
  );
}
