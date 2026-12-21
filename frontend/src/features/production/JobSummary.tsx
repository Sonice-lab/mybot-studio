// O03 상단: 작업 요약과 다른 화면으로 이동하는 링크
import { generatePath, Link } from 'react-router';
import { paths } from '../../app/router/paths';
import type { AdminJobDetail } from './jobDetailApi';
import {
  assigneeText,
  formatDateTime,
  kindLabel,
} from './jobDetailFormat';

export function JobSummary({
  job,
  meId,
}: {
  job: AdminJobDetail;
  meId: string | undefined;
}) {
  return (
    <section className="o03-card" aria-labelledby="o03-summary-title">
      <h2 id="o03-summary-title">작업 요약</h2>
      <dl className="o03-facts">
        <div>
          <dt>작업 ID</dt>
          <dd>{job.id}</dd>
        </div>
        <div>
          <dt>유형</dt>
          <dd>{kindLabel(job.kind)}</dd>
        </div>
        <div>
          <dt>현재 상태</dt>
          <dd>
            <span className="o03-badge">{job.displayStatus}</span>
          </dd>
        </div>
        <div>
          <dt>담당 운영자</dt>
          <dd>{assigneeText(job.assignedAdminId, meId)}</dd>
        </div>
        <div>
          <dt>챗봇 ID</dt>
          <dd>{job.botId}</dd>
        </div>
        <div>
          <dt>상담방 ID</dt>
          <dd>{job.roomId}</dd>
        </div>
        <div>
          <dt>생성일시</dt>
          <dd>{formatDateTime(job.createdAt)}</dd>
        </div>
        <div>
          <dt>수정일시</dt>
          <dd>{formatDateTime(job.updatedAt)}</dd>
        </div>
      </dl>
      <nav className="o03-links" aria-label="작업 관련 화면 이동">
        <Link className="button" to={paths.O02}>
          제작 목록
        </Link>
        <Link
          className="button"
          to={generatePath(paths.O04, { roomId: job.roomId })}
        >
          상담방
        </Link>
        <Link
          className="button"
          to={generatePath(paths.O05, { jobId: job.id })}
        >
          자료 검토
        </Link>
        <Link
          className="button"
          to={generatePath(paths.O07, { jobId: job.id })}
        >
          검수·생성
        </Link>
        <Link className="button" to={paths.O08}>
          환불 관리
        </Link>
      </nav>
    </section>
  );
}
