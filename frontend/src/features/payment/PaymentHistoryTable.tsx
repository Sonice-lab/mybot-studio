// C11 결제 내역 표: 행마다 환불 신청 링크 또는 불가 사유, 상세 펼침(추가 API 호출 없음)
// 환불 신청 버튼은 서버가 계산한 refundEligible 하나만 보고 보여줌
// 제작 완료 전 결제는 버튼을 보여 주되, 누르면 신청 대신 상담방 안내 모달 (신청은 접수되지 않음)
import { Fragment, useEffect, useRef, useState } from 'react';
import { generatePath, Link } from 'react-router';
import { paths } from '../../app/router/paths';
import type { PaymentView } from './paymentApi';
import {
  botLabel,
  formatAmount,
  formatDateTime,
  paymentKindLabel,
  paymentStatusLabel,
  refundIneligibleMessage,
  refundIneligibleSummary,
} from './paymentFormat';
import './paymentHistory.css';

interface PaymentHistoryTableProps {
  items: readonly PaymentView[];
  botNames: Readonly<Record<string, string>>;
}

const COLUMN_COUNT = 7;

function refundLink(paymentId: string): string {
  return `${generatePath(paths.C12, { refundId: 'new' })}?paymentId=${encodeURIComponent(paymentId)}`;
}

function statusClass(status: string): string {
  switch (status) {
    case 'PAID':
      return 'c11-badge c11-badge--paid';
    case 'PARTIALLY_REFUNDED':
      return 'c11-badge c11-badge--partial';
    case 'REFUNDED':
      return 'c11-badge c11-badge--refunded';
    default:
      return 'c11-badge';
  }
}

function PaymentDetail({
  payment,
  botNames,
}: {
  payment: PaymentView;
  botNames: Readonly<Record<string, string>>;
}) {
  const botName = botLabel(payment.botId, botNames);
  const issued = payment.botId in botNames;
  return (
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
        <dt>대상 챗봇</dt>
        <dd>
          {issued ? (
            <Link to={generatePath(paths.C07, { botId: payment.botId })}>
              {botName}
            </Link>
          ) : (
            botName
          )}
        </dd>
      </div>
      <div>
        <dt>결제 금액</dt>
        <dd>{formatAmount(payment.amount, payment.currency)}</dd>
      </div>
      <div>
        <dt>환불 완료 금액</dt>
        <dd>{formatAmount(payment.refundedAmount, payment.currency)}</dd>
      </div>
      <div>
        <dt>환불 안내</dt>
        <dd>
          {payment.refundEligible
            ? '환불을 신청할 수 있는 결제입니다.'
            : refundIneligibleMessage(payment.refundIneligibleReason)}
        </dd>
      </div>
    </dl>
  );
}

export function PaymentHistoryTable({
  items,
  botNames,
}: PaymentHistoryTableProps) {
  const [openIds, setOpenIds] = useState<ReadonlySet<string>>(new Set());
  const [noticeOpen, setNoticeOpen] = useState(false);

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
            <th scope="col">결제일시</th>
            <th scope="col">유형</th>
            <th scope="col">상품명</th>
            <th scope="col">대상 챗봇</th>
            <th scope="col">결제 금액</th>
            <th scope="col">상태</th>
            <th scope="col">환불</th>
          </tr>
        </thead>
        <tbody>
          {items.map((payment) => {
            const open = openIds.has(payment.id);
            const detailId = `c11-detail-${payment.id}`;
            return (
              <Fragment key={payment.id}>
                <tr className="c11-row">
                  <td data-label="결제일시">
                    {formatDateTime(payment.paidAt)}
                  </td>
                  <td data-label="유형">{paymentKindLabel(payment.kind)}</td>
                  <td data-label="상품명">{payment.productName}</td>
                  <td data-label="대상 챗봇">
                    {botLabel(payment.botId, botNames)}
                  </td>
                  <td data-label="결제 금액">
                    <span>
                      {formatAmount(payment.amount, payment.currency)}
                    </span>
                    {payment.refundedAmount > 0 && (
                      <span className="c11-sub">
                        환불{' '}
                        {formatAmount(payment.refundedAmount, payment.currency)}
                      </span>
                    )}
                  </td>
                  <td data-label="상태">
                    <span className={statusClass(payment.status)}>
                      {paymentStatusLabel(payment.status)}
                    </span>
                  </td>
                  <td data-label="환불">
                    <div className="c11-refund">
                      {payment.refundEligible ? (
                        <Link
                          className="c11-refund-link"
                          to={refundLink(payment.id)}
                        >
                          환불 신청
                        </Link>
                      ) : payment.refundIneligibleReason ===
                        'PRODUCTION_NOT_COMPLETED' ? (
                        <button
                          type="button"
                          className="c11-refund-link c11-refund-button"
                          onClick={() => setNoticeOpen(true)}
                        >
                          환불 신청
                        </button>
                      ) : (
                        <span className="c11-sub">
                          {refundIneligibleSummary(
                            payment.refundIneligibleReason,
                          )}
                        </span>
                      )}
                      {/* 반려된 뒤에는 다시 신청할 수 있으므로 신청 버튼과 이전 신청 링크를 같이 보여줌 */}
                      {payment.refundRequestId && (
                        <Link
                          className="c11-detail-link"
                          to={generatePath(paths.C12, {
                            refundId: payment.refundRequestId,
                          })}
                        >
                          {payment.refundEligible
                            ? '이전 신청 보기'
                            : '환불 상세'}
                        </Link>
                      )}
                      <button
                        type="button"
                        className="button c11-toggle"
                        aria-expanded={open}
                        aria-controls={detailId}
                        onClick={() => toggle(payment.id)}
                      >
                        {open ? '닫기' : '상세 보기'}
                      </button>
                    </div>
                  </td>
                </tr>
                {open && (
                  <tr className="c11-detail-row">
                    <td colSpan={COLUMN_COUNT} id={detailId}>
                      <PaymentDetail payment={payment} botNames={botNames} />
                    </td>
                  </tr>
                )}
              </Fragment>
            );
          })}
        </tbody>
      </table>
      {noticeOpen && (
        <ProductionRefundNotice onClose={() => setNoticeOpen(false)} />
      )}
    </>
  );
}

// 제작 완료 전 결제의 [환불 신청]: 신청 화면 대신 상담방으로 안내
function ProductionRefundNotice({ onClose }: { onClose: () => void }) {
  const dialogRef = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    const dialog = dialogRef.current;
    dialog?.showModal();
    return () => {
      if (dialog?.open) dialog.close();
    };
  }, []);

  return (
    <dialog
      ref={dialogRef}
      className="c11-notice"
      aria-labelledby="c11-notice-title"
      onCancel={(event) => {
        event.preventDefault();
        onClose();
      }}
    >
      <h3 id="c11-notice-title">상담방에서 문의해 주세요</h3>
      <p>{refundIneligibleMessage('PRODUCTION_NOT_COMPLETED')}</p>
      <div className="c11-notice__actions">
        <Link className="c11-refund-link" to={paths.C03}>
          문의로 가기
        </Link>
        <button type="button" className="button" onClick={onClose}>
          닫기
        </button>
      </div>
    </dialog>
  );
}
