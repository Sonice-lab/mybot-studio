// O02 제작 작업 목록 표 (조회·이동 전용)
import { generatePath, Link } from 'react-router';
import { paths } from '../../app/router/paths';
import type { AdminJobListItem } from './adminJobListApi';
import './adminJobList.css';
import {
  assigneeText,
  formatDateTime,
  kindLabel,
  textOrDash,
} from './jobDetailFormat';

interface AdminJobListTableProps {
  items: readonly AdminJobListItem[];
  meId: string | undefined;
}

export function AdminJobListTable({ items, meId }: AdminJobListTableProps) {
  return (
    <div className="o02-table-wrap">
      <table className="o02-table">
        <caption className="o02-sr-only">제작 작업 목록</caption>
        <thead>
          <tr>
            <th scope="col">작업 번호</th>
            <th scope="col">고객</th>
            <th scope="col">사이트</th>
            <th scope="col">유형</th>
            <th scope="col">상태</th>
            <th scope="col">담당 운영자</th>
            <th scope="col">신청일시</th>
            <th scope="col">이동</th>
          </tr>
        </thead>
        <tbody>
          {items.map((item) => {
            const detailPath = generatePath(paths.O03, { jobId: item.id });
            return (
              <tr key={item.id}>
                <td>
                  <Link to={detailPath} className="o02-id-link">
                    #{item.id}
                  </Link>
                </td>
                <td>{textOrDash(item.customerName)}</td>
                <td>{textOrDash(item.siteName)}</td>
                <td>{kindLabel(item.kind)}</td>
                <td>
                  <span className="o02-badge">{item.displayStatus}</span>
                </td>
                <td>{assigneeText(item.assignedAdminId, meId)}</td>
                <td>{formatDateTime(item.createdAt)}</td>
                <td>
                  <div className="o02-actions">
                    <Link to={detailPath} className="o02-action-primary">
                      작업 상세
                    </Link>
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
