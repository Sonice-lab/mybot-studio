// O05 제출 이력 (API-03-06): 최신순, 커서 "더 보기", 버전별 PDF 열람
import { useCallback } from 'react';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { formatBytes, formatDateTime } from './jobDetailFormat';
import { SubmissionPdfButton } from './SubmissionPdfButton';
import { listSubmissions } from './submissionReviewApi';
import { useCursorFeed } from './useCursorFeed';
import type { SubmissionView } from './jobDetailApi';

const LOAD_FAILED = '제출 이력을 불러오지 못했습니다.';

export function SubmissionHistorySection({
  jobId,
  currentSubmissionId,
}: {
  jobId: string;
  currentSubmissionId: string | null;
}) {
  const fetchPage = useCallback(
    (cursor?: string) => listSubmissions(jobId, cursor),
    [jobId],
  );
  const { state, more, reload, loadMore } = useCursorFeed<SubmissionView>(
    fetchPage,
    LOAD_FAILED,
  );

  return (
    <section className="o05-card" aria-labelledby="o05-history-title">
      <h2 id="o05-history-title">제출 이력</h2>

      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView message={state.message} onRetry={reload} />
      )}
      {state.status === 'ready' && state.items.length === 0 && (
        <EmptyView message="제출 이력이 없습니다." />
      )}
      {state.status === 'ready' && state.items.length > 0 && (
        <>
          <div className="o05-table-wrap">
            <table className="o05-table">
              <thead>
                <tr>
                  <th scope="col">버전</th>
                  <th scope="col">파일명</th>
                  <th scope="col">쪽수</th>
                  <th scope="col">크기</th>
                  <th scope="col">사이트 이름</th>
                  <th scope="col">제출일시</th>
                  <th scope="col">PDF</th>
                </tr>
              </thead>
              <tbody>
                {state.items.map((item) => (
                  <tr key={item.id}>
                    <td>
                      {item.version}차
                      {item.id === currentSubmissionId && (
                        <span className="o05-badge o05-badge--current">
                          현재
                        </span>
                      )}
                    </td>
                    <td>{item.fileName}</td>
                    <td>{item.pageCount}쪽</td>
                    <td>{formatBytes(item.sizeBytes)}</td>
                    <td>{item.siteName}</td>
                    <td>{formatDateTime(item.createdAt)}</td>
                    <td>
                      <SubmissionPdfButton
                        submissionId={item.id}
                        fileName={item.fileName}
                      />
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          {more.error && (
            <p className="o05-error" role="alert">
              {more.error}
            </p>
          )}
          {state.nextCursor && (
            <p>
              <SubmitButton
                type="button"
                className="button"
                pending={more.pending}
                pendingText="불러오는 중…"
                onClick={() => void loadMore()}
              >
                {more.error ? '다시 시도' : '더 보기'}
              </SubmitButton>
            </p>
          )}
        </>
      )}
    </section>
  );
}
