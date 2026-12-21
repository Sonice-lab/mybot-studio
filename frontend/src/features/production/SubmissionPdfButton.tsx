// O05 PDF 열람 버튼과 현재 제출 자료 카드 (API-03-07)
// 누를 때마다 단기 URL을 새로 발급해 새 탭으로 열고, 팝업이 막히면 다운로드로 대체
import { useState } from 'react';
import { EmptyView } from '../../shared/ui/EmptyView';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import type { SubmissionView } from './jobDetailApi';
import { formatBytes, formatDateTime, textOrDash } from './jobDetailFormat';
import {
  PDF_MSG_FAILED,
  PdfOpenError,
  openSubmissionPdf,
} from './submissionReviewApi';

const MSG_POPUP_BLOCKED =
  '브라우저에서 새 탭 열기가 차단되어 PDF를 다운로드했습니다.';

export function SubmissionPdfButton({
  submissionId,
  fileName,
  label = 'PDF 열람',
}: {
  submissionId: string;
  fileName: string;
  label?: string;
}) {
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const open = async () => {
    if (pending) return;
    setPending(true);
    setError(null);
    setNotice(null);
    try {
      const result = await openSubmissionPdf(submissionId, fileName);
      if (result === 'downloaded') setNotice(MSG_POPUP_BLOCKED);
    } catch (caught) {
      setError(caught instanceof PdfOpenError ? caught.message : PDF_MSG_FAILED);
    } finally {
      setPending(false);
    }
  };

  return (
    <span className="o05-pdf">
      <SubmitButton
        type="button"
        className="button"
        pending={pending}
        pendingText="열람 준비 중…"
        onClick={() => void open()}
      >
        {label}
      </SubmitButton>
      {error && (
        <span className="o05-error o05-pdf__message" role="alert">
          {error}
        </span>
      )}
      {notice && (
        <span className="o05-muted o05-pdf__message" role="status">
          {notice}
        </span>
      )}
    </span>
  );
}

export function SubmissionDetailCard({
  submission,
}: {
  submission: SubmissionView | null;
}) {
  return (
    <section className="o05-card" aria-labelledby="o05-current-title">
      <h2 id="o05-current-title">현재 제출 자료</h2>
      {!submission && <EmptyView message="아직 제출된 자료가 없습니다." />}
      {submission && (
        <>
          <dl className="o05-facts">
            <div>
              <dt>제출 버전</dt>
              <dd>{submission.version}차</dd>
            </div>
            <div>
              <dt>파일명</dt>
              <dd>{submission.fileName}</dd>
            </div>
            <div>
              <dt>파일 크기</dt>
              <dd>{formatBytes(submission.sizeBytes)}</dd>
            </div>
            <div>
              <dt>쪽수</dt>
              <dd>{submission.pageCount}쪽</dd>
            </div>
            <div>
              <dt>사이트 이름</dt>
              <dd>{submission.siteName}</dd>
            </div>
            <div>
              <dt>공식 문의처 안내</dt>
              <dd>{textOrDash(submission.contactText)}</dd>
            </div>
            <div>
              <dt>공식 문의처 주소</dt>
              <dd>{textOrDash(submission.contactUrl)}</dd>
            </div>
            <div>
              <dt>제출일시</dt>
              <dd>{formatDateTime(submission.createdAt)}</dd>
            </div>
          </dl>
          <p>
            <SubmissionPdfButton
              submissionId={submission.id}
              fileName={submission.fileName}
            />
          </p>
          <p className="o05-muted">
            PDF 본문은 이 화면에서 수정할 수 없습니다. 열람 링크는 발급 후 5분간
            유효하며, 만료되면 열람 버튼을 다시 눌러 주세요.
          </p>
        </>
      )}
    </section>
  );
}
