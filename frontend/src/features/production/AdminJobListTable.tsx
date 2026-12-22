// O02 제작 작업 목록 표 (조회·이동 전용)
import { generatePath, Link } from 'react-router';
import { useEffect, useId, useState } from 'react';
import { createPortal } from 'react-dom';
import { paths } from '../../app/router/paths';
import type { AdminJobListItem } from './adminJobListApi';
import './adminJobList.css';
import { assigneeText, kindLabel } from './jobDetailFormat';

const listDateTime = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Seoul',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
});

const positiveStatuses = new Set(['제작 완료', '환불 완료']);
const negativeStatuses = new Set([
  '테스트 실패',
  '생성 실패',
  '제작 지연',
  '견적 만료',
  '신청 취소',
  '제작 불가',
  '환불 검토 필요',
]);

function statusBadge(item: AdminJobListItem) {
  let label = item.displayStatus;
  if (label === '검수 중' && item.status === 'TEST_FAILED')
    label = '테스트 실패';
  if (label === '검수 중' && item.status === 'INSPECTION') label = '검수 대기';

  const tone = positiveStatuses.has(label)
    ? 'positive'
    : negativeStatuses.has(label)
      ? 'negative'
      : 'neutral';
  return { label, tone };
}

function ScrollableName({
  value,
  fallback,
}: {
  value: string | null;
  fallback: string;
}) {
  const tooltipId = useId();
  const [tooltip, setTooltip] = useState<{
    left: number;
    top: number;
    below: boolean;
  } | null>(null);

  const showTooltip = (element: HTMLElement) => {
    if (!value || element.scrollWidth <= element.clientWidth) return;
    const rect = element.getBoundingClientRect();
    const halfWidth = Math.min(180, (window.innerWidth - 24) / 2);
    const below = rect.top < 80;
    setTooltip({
      left: Math.min(
        Math.max(rect.left + rect.width / 2, halfWidth + 12),
        window.innerWidth - halfWidth - 12,
      ),
      top: below ? rect.bottom + 8 : rect.top - 8,
      below,
    });
  };

  useEffect(() => {
    if (!tooltip) return;
    const hide = () => setTooltip(null);
    window.addEventListener('resize', hide);
    window.addEventListener('scroll', hide);
    return () => {
      window.removeEventListener('resize', hide);
      window.removeEventListener('scroll', hide);
    };
  }, [tooltip]);

  return (
    <>
      <div
        className="o02-name-scroll"
        tabIndex={value ? 0 : undefined}
        aria-describedby={tooltip ? tooltipId : undefined}
        onMouseEnter={(event) => showTooltip(event.currentTarget)}
        onMouseLeave={() => setTooltip(null)}
        onFocus={(event) => showTooltip(event.currentTarget)}
        onBlur={() => setTooltip(null)}
        onKeyDown={(event) => {
          if (event.key === 'Escape') setTooltip(null);
        }}
      >
        <span>{value || fallback}</span>
      </div>
      {tooltip &&
        createPortal(
          <div
            id={tooltipId}
            role="tooltip"
            className={`o02-name-tooltip${tooltip.below ? ' o02-name-tooltip--below' : ''}`}
            style={{ left: tooltip.left, top: tooltip.top }}
          >
            {value}
          </div>,
          document.body,
        )}
    </>
  );
}

interface AdminJobListTableProps {
  items: readonly AdminJobListItem[];
  meId: string | undefined;
  onOpenDetail: (jobId: string) => void;
}

export function AdminJobListTable({
  items,
  meId,
  onOpenDetail,
}: AdminJobListTableProps) {
  return (
    <div className="o02-table-wrap">
      <table className="o02-table">
        <caption className="o02-sr-only">제작 작업 목록</caption>
        <colgroup>
          <col className="o02-col-number" />
          <col className="o02-col-name" />
          <col className="o02-col-name" />
          <col className="o02-col-kind" />
          <col className="o02-col-status" />
          <col className="o02-col-assignee" />
          <col className="o02-col-date" />
          <col className="o02-col-actions" />
        </colgroup>
        <thead>
          <tr>
            <th scope="col">작업 번호</th>
            <th scope="col">고객</th>
            <th scope="col">사이트명</th>
            <th scope="col">유형</th>
            <th scope="col">상태</th>
            <th scope="col">담당 운영자</th>
            <th scope="col">신청일시</th>
            <th scope="col">이동</th>
          </tr>
        </thead>
        <tbody>
          {items.map((item) => {
            const badge = statusBadge(item);
            return (
              <tr key={item.id}>
                <td className="o02-job-number">#{item.id}</td>
                <td className="o02-name-cell">
                  <ScrollableName value={item.customerName} fallback="-" />
                </td>
                <td className="o02-name-cell">
                  <ScrollableName value={item.siteName} fallback="미입력" />
                </td>
                <td>{kindLabel(item.kind)}</td>
                <td>
                  <span className={`o02-badge o02-badge--${badge.tone}`}>
                    {badge.label}
                  </span>
                </td>
                <td>
                  {item.assignedAdminId !== null &&
                  item.assignedAdminId === meId ? (
                    <strong>본인</strong>
                  ) : (
                    assigneeText(item.assignedAdminId, meId)
                  )}
                </td>
                <td>{listDateTime.format(new Date(item.createdAt))}</td>
                <td>
                  <div className="o02-actions">
                    <button
                      type="button"
                      className="o02-action-primary"
                      onClick={() => onOpenDetail(item.id)}
                    >
                      작업 상세
                    </button>
                    <Link
                      to={generatePath(paths.O04, { roomId: item.roomId })}
                      className="button"
                    >
                      상담방
                    </Link>
                  </div>
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}
