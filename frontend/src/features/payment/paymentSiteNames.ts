import { productionApi } from '../production/productionApi';
import { submissionApi } from '../production/submissionApi';

export async function loadSubmissionSiteNames(
  missing: Set<string>,
  isActive: () => boolean,
): Promise<Record<string, string>> {
  const jobs = new Map<string, string>();
  let cursor: string | undefined;
  const visited = new Set<string>();
  while (missing.size > 0 && isActive()) {
    const page = await productionApi.listMine({
      kind: 'INITIAL',
      cursor,
      limit: 100,
    });
    for (const job of page.items) {
      if (missing.delete(job.botId)) jobs.set(job.botId, job.id);
    }
    if (!page.nextCursor || visited.has(page.nextCursor)) break;
    cursor = page.nextCursor;
    visited.add(cursor);
  }

  if (!isActive()) return {};
  const names = await Promise.allSettled(
    [...jobs].map(async ([botId, jobId]) => {
      const job = await submissionApi.getJob(jobId);
      return [botId, job.latestSubmission?.siteName.trim() || '—'] as const;
    }),
  );
  return Object.fromEntries(
    names.flatMap((name) => (name.status === 'fulfilled' ? [name.value] : [])),
  );
}
