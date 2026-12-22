// O03 상단: 작업 요약
import type { AdminJobDetail } from './jobDetailApi';
import { assigneeText, formatDateTime, kindLabel } from './jobDetailFormat';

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
      <dl className="o03-facts o03-summary-facts">
        <div>
          <dt>작업 ID</dt>
          <dd>{job.id}</dd>
        </div>
        <div>
          <dt>유형</dt>
          <dd>{kindLabel(job.kind)}</dd>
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
          <dt>생성 일시</dt>
          <dd>{formatDateTime(job.createdAt)}</dd>
        </div>
        <div>
          <dt>수정 일시</dt>
          <dd>{formatDateTime(job.updatedAt)}</dd>
        </div>
      </dl>
    </section>
  );
}
