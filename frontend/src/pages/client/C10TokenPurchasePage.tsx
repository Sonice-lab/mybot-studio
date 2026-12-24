// C10 토큰 결제 (#28, F-TOK-002, API-04-02·04-03·04-05)
// 흐름: 챗봇·상품 선택 → 주문 생성 → (포트원 결제창) → 확정 → 성공하면 C09로 이동
// 주문 응답에 pgCheckout이 있으면 포트원 결제창으로 받은 결제 토큰으로 확정하고,
// pgCheckout이 null이면(포트원 설정이 없는 local·test) 모의 토큰으로 확정 (Fake PG가 성공 처리)
// 선택한 챗봇의 현재 잔액을 보여 주고, 충전이 끝나면 C09에 "N개를 충전했습니다" 안내를 넘김
// 결제 결과가 바로 나오지 않으면 결제 버튼을 끄고(두 번 결제 방지) 결과만 다시 확인하는 버튼을 보여 줌
// 탈퇴를 신청한 계정은 충전할 수 없으므로 버튼을 미리 끄고 이유를 보여 줌
// 스타일: 공통 화면 모양(shared/ui/screen.css) + 이 화면의 배치(C10TokenPurchasePage.css)
import { useEffect, useState } from 'react';
import { generatePath, useNavigate, useSearchParams } from 'react-router';
import { useAuth } from '../../app/providers/useAuth';
import { paths } from '../../app/router/paths';
import { chatbotApi } from '../../features/chatbot/chatbotApi';
import type { BotView } from '../../features/chatbot/types';
import {
  EMPTY_TOKEN_CODE,
  requestPgPayment,
} from '../../features/payment/pgPayment';
import {
  PG_CANCELED_MESSAGE,
  PG_FAILED_MESSAGE,
  PG_NO_TOKEN_MESSAGE,
} from '../../features/production/productionPaymentFormat';
import { tokenApi } from '../../features/token/tokenApi';
import type { OrderView, TokenProduct } from '../../features/token/orderTypes';
import { ApiError } from '../../shared/api/ApiError';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import '../../shared/ui/screen.css';
import './C10TokenPurchasePage.css';

type PageState =
  | { status: 'loading' }
  | { status: 'error'; message: string }
  | { status: 'ready'; bots: BotView[]; products: TokenProduct[] };

type Submit =
  | { status: 'idle' }
  | { status: 'busy' }
  | { status: 'pending'; order: OrderView; checking: boolean; message: string } // 결제는 요청했지만 아직 확인 중 (202)
  | { status: 'canceled' } // 사용자가 결제창을 닫음
  | { status: 'error'; message: string };

// 서버 코드별 안내. 서버 기본 문구가 충전 상황과 안 맞는 것(REFUND_BLOCKED 등)은 화면에서 바꿈
function toMessage(error: unknown): string {
  if (error instanceof ApiError) {
    switch (error.code) {
      case 'REFUND_BLOCKED':
        return '환불이 진행 중인 챗봇은 충전할 수 없습니다.';
      case 'INVALID_STATE':
        return '지금은 이 챗봇을 충전할 수 없습니다.';
      case 'RESOURCE_NOT_FOUND':
        return '챗봇을 찾을 수 없습니다.';
      case 'PAYMENT_APPROVAL_FAILED':
        return '결제가 승인되지 않았습니다. 다시 시도해 주세요.';
      case 'ORDER_EXPIRED':
        return '결제 시간이 지났습니다. 다시 시도해 주세요.';
      default:
        return error.message;
    }
  }
  return '충전을 처리하지 못했습니다. 다시 시도해 주세요.';
}

const PENDING_MESSAGE =
  '결제를 확인하고 있습니다. 다시 결제하지 말고 잠시 후 결과를 확인해 주세요.';
const STILL_PENDING_MESSAGE =
  '아직 결제 결과가 나오지 않았습니다. 다시 결제하지 말고 잠시 후 다시 확인해 주세요.';
const CHECK_FAILED_MESSAGE =
  '결제 결과를 확인하지 못했습니다. 다시 결제하지 말고 잠시 후 다시 확인해 주세요.';

// 확정 요청의 응답을 못 받은 경우(연결 끊김·서버 오류): 결제됐을 수 있으므로 실패로 단정하지 않음
function isResultUnknown(error: unknown): boolean {
  return (
    error instanceof ApiError &&
    error.code !== 'PAYMENT_GATEWAY_UNAVAILABLE' &&
    (error.status === 0 || error.status >= 500)
  );
}

function won(amount: number): string {
  return `${amount.toLocaleString('ko-KR')}원`;
}

// 상품 카드 위 한 줄 소개 (화면 문구라 서버에 없음). 모르는 상품 코드는 소개 없이 표시
const PRODUCT_TAGS: Record<string, string> = {
  TOKEN_100: '소규모 테스트',
  TOKEN_500: '가장 인기',
  TOKEN_1000: '대용량 할인',
};

// 상품 카드는 수량이 적은 것부터 (처음 선택은 서버 목록의 첫 상품 그대로)
function sortByQuantity(products: TokenProduct[]): TokenProduct[] {
  return [...products].sort((a, b) => a.quantity - b.quantity);
}

// 잔액 한 줄: 불러오는 중이거나 실패하면 null (충전은 막지 않음)
type Balance = { botId: string; available: number } | null;

export function C10TokenPurchasePage() {
  const navigate = useNavigate();
  const { me } = useAuth();
  const withdrawalRequested = me?.status === 'WITHDRAWAL_REQUESTED';
  const [balance, setBalance] = useState<Balance>(null);
  const [searchParams] = useSearchParams();
  const [state, setState] = useState<PageState>({ status: 'loading' });
  const [reloadKey, setReloadKey] = useState(0);
  const [botId, setBotId] = useState(searchParams.get('botId') ?? '');
  const [productCode, setProductCode] = useState('');
  const [submit, setSubmit] = useState<Submit>({ status: 'idle' });
  // 마지막 주문에서 포트원 설정이 없었는지 (주문을 만들어 봐야 알 수 있어 처음에는 false)
  const [mockMode, setMockMode] = useState(false);

  // 챗봇 목록과 상품을 동시에 요청. C09에서 왔으면 그 챗봇을 미리 선택
  useEffect(() => {
    let cancelled = false;
    void (async () => {
      try {
        const [botPage, productView] = await Promise.all([
          chatbotApi.list(),
          tokenApi.getProducts(),
        ]);
        if (cancelled) return;
        const bots = botPage.items;
        const products = productView.products;
        setState({ status: 'ready', bots, products });
        setBotId((current) =>
          bots.some((bot) => bot.id === current)
            ? current
            : (bots[0]?.id ?? ''),
        );
        setProductCode((current) => current || (products[0]?.code ?? ''));
      } catch (error) {
        if (!cancelled)
          setState({ status: 'error', message: toMessage(error) });
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [reloadKey]);

  const retry = () => {
    setState({ status: 'loading' });
    setReloadKey((key) => key + 1);
  };

  // 고른 챗봇의 현재 잔액. 다른 챗봇으로 바꾸면 늦게 온 옛 응답은 버림
  useEffect(() => {
    if (!botId) return;
    let cancelled = false;
    tokenApi.getWallet(botId).then(
      (wallet) => {
        if (!cancelled) setBalance({ botId, available: wallet.available });
      },
      () => {
        if (!cancelled) setBalance(null);
      },
    );
    return () => {
      cancelled = true;
    };
  }, [botId]);

  const charge = async () => {
    if (
      submit.status === 'busy' ||
      submit.status === 'pending' ||
      !botId ||
      !productCode
    )
      return;
    setSubmit({ status: 'busy' });
    try {
      const order = await tokenApi.createOrder(botId, productCode);
      setMockMode(order.pgCheckout === null);
      let paymentToken = `mock-${order.pgPaymentId}`;
      if (order.pgCheckout !== null) {
        const result = await requestPgPayment({
          pgCheckout: order.pgCheckout,
          paymentId: order.pgPaymentId,
          orderName:
            order.tokenQuantity === null
              ? '토큰 충전'
              : `토큰 ${order.tokenQuantity.toLocaleString('ko-KR')}개`,
          amount: order.amount,
        });
        if (result.kind === 'canceled') {
          setSubmit({ status: 'canceled' });
          return;
        }
        if (result.kind === 'failed') {
          setSubmit({
            status: 'error',
            message:
              result.code === EMPTY_TOKEN_CODE
                ? PG_NO_TOKEN_MESSAGE
                : PG_FAILED_MESSAGE,
          });
          return;
        }
        paymentToken = result.paymentToken;
      }
      await confirm(order, paymentToken);
    } catch (error) {
      setSubmit({ status: 'error', message: toMessage(error) });
    }
  };

  const goToTokens = (order: OrderView) => {
    const notice =
      order.tokenQuantity === null
        ? '토큰을 충전했습니다.'
        : `토큰 ${order.tokenQuantity.toLocaleString('ko-KR')}개를 충전했습니다.`;
    navigate(generatePath(paths.C09, { botId: order.botId }), {
      state: { notice },
    });
  };

  const confirm = async (order: OrderView, paymentToken: string) => {
    let message = PENDING_MESSAGE;
    try {
      const confirmed = await tokenApi.confirmOrder(order.id, paymentToken);
      if (confirmed.status === 'PAID') {
        goToTokens(order);
        return;
      }
    } catch (error) {
      if (!isResultUnknown(error)) throw error;
      message = CHECK_FAILED_MESSAGE;
    }
    setSubmit({ status: 'pending', order, checking: false, message });
  };

  // 새로 결제하지 않고 같은 주문의 결과만 다시 확인
  const recheck = async (order: OrderView) => {
    setSubmit({
      status: 'pending',
      order,
      checking: true,
      message: PENDING_MESSAGE,
    });
    try {
      const checked = await tokenApi.confirmOrder(order.id);
      if (checked.status === 'PAID') {
        goToTokens(order);
        return;
      }
      setSubmit({
        status: 'pending',
        order,
        checking: false,
        message: STILL_PENDING_MESSAGE,
      });
    } catch (error) {
      if (isResultUnknown(error)) {
        setSubmit({
          status: 'pending',
          order,
          checking: false,
          message: CHECK_FAILED_MESSAGE,
        });
        return;
      }
      // 확정 요청이 서버에 닿지 않은 주문은 토큰 없이 확인할 수 없음(400) → 결제되지 않은 상태
      setSubmit({
        status: 'error',
        message:
          error instanceof ApiError && error.code === 'VALIDATION_FAILED'
            ? '결제가 완료되지 않았습니다. 다시 결제해 주세요.'
            : toMessage(error),
      });
    }
  };

  const selectedBot =
    state.status === 'ready'
      ? state.bots.find((bot) => bot.id === botId)
      : undefined;
  const selectedProduct =
    state.status === 'ready'
      ? state.products.find((product) => product.code === productCode)
      : undefined;
  const refundBlocked = selectedBot?.refundBlocked ?? false;
  const blocked = refundBlocked || withdrawalRequested;

  return (
    <section className="screen c10">
      <header className="screen__header">
        <div>
          <h1>토큰 결제</h1>
          <p className="screen__sub">충전한 토큰은 선택한 챗봇에 적립됩니다.</p>
        </div>
      </header>

      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView message={state.message} onRetry={retry} />
      )}
      {state.status === 'ready' && state.bots.length === 0 && (
        <EmptyView message="충전할 수 있는 챗봇이 없습니다. 챗봇이 발급된 뒤 충전할 수 있습니다." />
      )}
      {state.status === 'ready' && state.bots.length > 0 && (
        <form
          className="screen-card c10__form"
          onSubmit={(event) => {
            event.preventDefault();
            void charge();
          }}
        >
          <div className="screen-field">
            <label htmlFor="c10-bot">충전할 챗봇 선택</label>
            <select
              id="c10-bot"
              value={botId}
              disabled={submit.status === 'busy'}
              onChange={(event) => {
                setBotId(event.target.value);
                setBalance(null);
                setSubmit({ status: 'idle' });
              }}
            >
              {state.bots.map((bot) => (
                <option key={bot.id} value={bot.id}>
                  {bot.botName ?? bot.siteName ?? `챗봇 ${bot.id}`}
                  {bot.refundBlocked ? ' (환불 진행 중)' : ''}
                </option>
              ))}
            </select>
            <span className="screen-note">
              현재 잔액:{' '}
              {balance && balance.botId === botId
                ? `${balance.available.toLocaleString('ko-KR')}개`
                : '확인 중…'}
            </span>
          </div>

          <fieldset
            className="screen-options c10__products"
            disabled={submit.status === 'busy'}
          >
            <legend>상품</legend>
            {sortByQuantity(state.products).map((product) => (
              <label key={product.code} className="screen-option c10__product">
                <input
                  type="radio"
                  name="product"
                  value={product.code}
                  checked={productCode === product.code}
                  onChange={() => setProductCode(product.code)}
                />
                <span className="c10__product-text">
                  {PRODUCT_TAGS[product.code] && (
                    <span className="c10__tag">
                      {PRODUCT_TAGS[product.code]}
                    </span>
                  )}
                  <strong className="c10__quantity">
                    {product.quantity.toLocaleString('ko-KR')} 토큰
                  </strong>
                  <span className="c10__price">{won(product.amount)}</span>
                </span>
              </label>
            ))}
          </fieldset>

          {selectedProduct && (
            <p className="c10__total">
              <span>최종 결제 금액</span>
              <strong className="c10__amount">
                {won(selectedProduct.amount)}
              </strong>
            </p>
          )}

          {withdrawalRequested && (
            <p className="screen-alert" role="alert">
              탈퇴를 신청한 계정은 토큰을 충전할 수 없습니다.
            </p>
          )}
          {!withdrawalRequested && refundBlocked && (
            <p className="screen-alert" role="alert">
              환불이 진행 중인 챗봇은 충전할 수 없습니다.
            </p>
          )}

          <p className="screen__actions">
            <button
              type="submit"
              className="button button--primary c10__submit"
              disabled={
                submit.status === 'busy' ||
                submit.status === 'pending' ||
                blocked ||
                !productCode
              }
            >
              {submit.status === 'busy'
                ? '처리 중…'
                : mockMode
                  ? '모의 충전'
                  : selectedProduct
                    ? `${won(selectedProduct.amount)} 결제하기`
                    : '결제하기'}
            </button>
          </p>

          {submit.status === 'pending' && (
            <>
              <p className="screen-status" role="status">
                {submit.message}
              </p>
              <p className="screen__actions">
                <SubmitButton
                  type="button"
                  className="button"
                  pending={submit.checking}
                  pendingText="확인 중…"
                  onClick={() => void recheck(submit.order)}
                >
                  결제 결과 다시 확인
                </SubmitButton>
              </p>
            </>
          )}
          {submit.status === 'canceled' && (
            <p className="screen-status" role="status">
              {PG_CANCELED_MESSAGE}
            </p>
          )}
          {submit.status === 'error' && (
            <p className="screen-alert" role="alert">
              {submit.message}
            </p>
          )}
        </form>
      )}
    </section>
  );
}
