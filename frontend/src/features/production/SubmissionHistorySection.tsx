// O05 제출 이력 (API-03-06): 최신순, 커서 "더 보기", 버전별 PDF 열람
import { useCallback, useState } from 'react';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { formatBytes, formatDateTime } from './jobDetailFormat';
import { SubmissionPdfButton, type PdfMessage } from './SubmissionPdfButton';
import { listSubmissions } from './submissionReviewApi';
import { useCursorFeed } from './useCursorFeed';
import type { SubmissionView } from './jobDetailApi';

const LOAD_FAILED = '제출 이력을 불러오지 못했습니다.';

export function SubmissionHistorySection({
  jobId,
  currentSubmissionId,
  active,
}: {
  jobId: string;
  currentSubmissionId: string | null;
  active: boolean;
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
    <section aria-label="제출 이력">
      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView message={state.message} onRetry={reload} />
      )}
      {state.status === 'ready' && state.items.length === 0 && (
        <EmptyView message="제출 이력이 없습니다." />
      )}
      {state.status === 'ready' && state.items.length > 0 && (
        <>
          <SubmissionHistoryTable
            key={String(active)}
            items={state.items}
            currentSubmissionId={currentSubmissionId}
          />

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

function SubmissionHistoryTable({
  items,
  currentSubmissionId,
}: {
  items: SubmissionView[];
  currentSubmissionId: string | null;
}) {
  const [pdfMessages, setPdfMessages] = useState<
    Record<string, PdfMessage | null>
  >({});

  return (
    <>
      {items.map((item) => {
        const message = pdfMessages[item.id];
        if (!message) return null;
        return (
          <p
            key={item.id}
            className={`o05-history-pdf-message ${message.type === 'error' ? 'o05-error' : 'o05-muted'}`}
            role={message.type === 'error' ? 'alert' : 'status'}
          >
            v{item.version} {message.text}
          </p>
        );
      })}

      <div className="o05-table-wrap">
        <table className="o05-table">
          <thead>
            <tr>
              <th scope="col">제출 버전</th>
              <th scope="col">파일명</th>
              <th scope="col">파일 크기</th>
              <th scope="col">총 페이지 수</th>
              <th scope="col">사이트명</th>
              <th scope="col">제출 일시</th>
              <th scope="col">PDF</th>
            </tr>
          </thead>
          <tbody>
            {items.map((item) => (
              <tr key={item.id}>
                <td>
                  {item.id === currentSubmissionId ? (
                    <span
                      className="o05-badge"
                      aria-label={`현재 제출 버전 v${item.version}`}
                    >
                      v{item.version}
                    </span>
                  ) : (
                    <>v{item.version}</>
                  )}
                </td>
                <td>{item.fileName}</td>
                <td>{formatBytes(item.sizeBytes)}</td>
                <td>{item.pageCount} 페이지</td>
                <td>{item.siteName}</td>
                <td>{formatDateTime(item.createdAt)}</td>
                <td>
                  <SubmissionPdfButton
                    submissionId={item.id}
                    fileName={item.fileName}
                    onMessageChange={(message) =>
                      setPdfMessages((prev) => ({
                        ...prev,
                        [item.id]: message,
                      }))
                    }
                  />
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </>
  );
}
