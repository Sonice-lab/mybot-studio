// C16 탈퇴 영역 (#70, F-ACC-006, API-02-08)
// 회원정보 수정(P0)과 따로 불러서, 이 부분이 실패해도 수정 폼은 그대로 보임
// 탈퇴 신청 버튼은 API-02-09가 준비될 때까지 비활성 (제작 업무 확인·챗봇 비활성 계약 대기)
import { useEffect, useState } from 'react';
import { generatePath, Link } from 'react-router';
import { paths } from '../../app/router/paths';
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

// 막는 조건 한 줄: 이유 + 해결하러 갈 화면
function BlockerItem({ blocker }: { blocker: WithdrawalBlocker }) {
  switch (blocker.type) {
    case 'OPEN_REFUND':
      return (
        <li>
          진행 중인 환불이 있습니다.{' '}
          <Link to={generatePath(paths.C12, { refundId: blocker.refId })}>
            환불 상세 보기
          </Link>
        </li>
      );
    case 'REFUNDABLE_CHARGE':
      return (
        <li>
          사용하지 않은 충전 토큰이 있습니다. 환불을 신청하거나 사용한 뒤 탈퇴할
          수 있습니다.{' '}
          <Link
            to={`${generatePath(paths.C12, { refundId: 'new' })}?paymentId=${encodeURIComponent(blocker.refId)}`}
          >
            환불 신청하기
          </Link>
        </li>
      );
    case 'OPEN_JOB':
      return (
        <li>
          진행 중인 제작 업무가 있습니다.{' '}
          <Link to={paths.C03}>상담 내역 보기</Link>
        </li>
      );
    case 'SETTLEMENT_PENDING':
      // C11 결제 내역 화면이 준비되면 결제 내역 링크 추가 (#39)
      return (
        <li>
          환불이 끝난 챗봇에 정산되지 않은 충전 토큰이 남아 있습니다. 운영자가
          남은 금액을 정산한 뒤 탈퇴할 수 있습니다.
        </li>
      );
  }
}

function forfeitText({ basicTokens, paidTokens }: ForfeitSummary): string {
  const total = basicTokens + paidTokens;
  if (total === 0) return '탈퇴 시 포기하는 토큰은 없습니다.';
  return `탈퇴하면 남은 토큰 ${total.toLocaleString()}개(기본 ${basicTokens.toLocaleString()}개, 충전 ${paidTokens.toLocaleString()}개)가 환불 없이 사라집니다.`;
}

export function WithdrawalSection({
  withdrawalRequested,
}: {
  withdrawalRequested: boolean;
}) {
  const [state, setState] = useState<State>({ status: 'loading' });
  const [reloadKey, setReloadKey] = useState(0);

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

  return (
    <section aria-labelledby="withdrawal-title">
      <h2 id="withdrawal-title">회원 탈퇴</h2>
      <p>
        탈퇴를 신청하면 철회할 수 없습니다. 신청 후에는 새 제작·교체·충전을 할
        수 없고, 진행 중인 업무와 환불이 정리되면 모든 챗봇이 종료됩니다.
      </p>

      {withdrawalRequested && (
        <p role="status">
          탈퇴가 신청된 상태입니다. 아래 조건이 정리되면 탈퇴를 완료할 수
          있습니다.
        </p>
      )}

      {state.status === 'loading' && (
        <p role="status">탈퇴 조건을 확인하는 중…</p>
      )}

      {state.status === 'error' && (
        <p role="alert">
          탈퇴 조건을 불러오지 못했습니다.{' '}
          <button
            type="button"
            className="button"
            onClick={() => {
              setState({ status: 'loading' });
              setReloadKey((key) => key + 1);
            }}
          >
            다시 시도
          </button>
        </p>
      )}

      {state.status === 'ready' && (
        <>
          {state.eligibility.blockers.length > 0 ? (
            <>
              <p>먼저 아래 항목을 정리해야 탈퇴할 수 있습니다.</p>
              <ul>
                {state.eligibility.blockers.map((blocker) => (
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
        </>
      )}

      <button type="button" className="button" disabled>
        탈퇴 신청 (준비 중)
      </button>
    </section>
  );
}
