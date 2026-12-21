// C06 견적 확인·동의·결제 (F-QUO-002·003, F-PAY-001·002, API-03-03·13·14, API-04-01·04·05)
// 버튼 노출은 상태 문자열이 아니라 서버가 준 allowedActions만 보고 판단
// 스타일: features/production/productionPayment.css (c06- 접두사)
import { useCallback, useState, type ReactNode } from 'react';
import { generatePath, Link, useNavigate, useParams } from 'react-router';
import { paths } from '../../app/router/paths';
import { QuotePaymentActions } from '../../features/production/QuotePaymentActions';
import {
  QuoteHistorySection,
  QuoteSummaryCard,
} from '../../features/production/QuoteSummaryCard';
import {
  getCustomerJob,
  listJobQuotes,
  type CustomerJobDetail,
} from '../../features/production/productionPaymentApi';
import type { PageNotice } from '../../features/production/productionPaymentFormat';
import '../../features/production/productionPayment.css';
import { useLoad } from '../../shared/hooks/useLoad';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';

function PageHeader({
  status,
  backTo,
  backLabel,
}: {
  status?: string;
  backTo: string;
  backLabel: string;
}) {
  return (
    <header className="c06-header">
      <h1>제작 결제</h1>
      <p className="c06-subtitle">견적 확인·동의 및 결제</p>
      {status && (
        <p className="c06-status">
          현재 상태 <span className="c06-badge">{status}</span>
        </p>
      )}
      <Link className="button c06-back" to={backTo}>
        {backLabel}
      </Link>
    </header>
  );
}

function PageShell({ children }: { children: ReactNode }) {
  return <section className="c06-page">{children}</section>;
}

function JobInfo({ job }: { job: CustomerJobDetail }) {
  const submission = job.latestSubmission;
  return (
    <p className="c06-info">
      작업 #{job.id}
      {submission &&
        ` · ${submission.siteName} ${submission.version}차 제출 (${submission.fileName})`}
    </p>
  );
}

export function C06ProductionPaymentPage() {
  const { jobId = '' } = useParams();
  const navigate = useNavigate();
  const loadJob = useCallback(() => getCustomerJob(jobId), [jobId]);
  const loadQuotes = useCallback(() => listJobQuotes(jobId), [jobId]);
  const job = useLoad(loadJob, '작업 정보를 불러오지 못했습니다.');
  const quotes = useLoad(loadQuotes, '견적 이력을 불러오지 못했습니다.');
  const [notice, setNotice] = useState<PageNotice | null>(null);

  const refreshAll = (withQuotes: boolean) => {
    job.refresh();
    if (withQuotes) quotes.refresh();
  };

  if (job.state.status === 'loading') {
    return (
      <PageShell>
        <PageHeader backTo={paths.C03} backLabel="상담 내역으로 돌아가기" />
        <LoadingView />
      </PageShell>
    );
  }

  if (job.state.status === 'error') {
    const { httpStatus, message } = job.state;
    const notFound = httpStatus === 404;
    const forbidden = httpStatus === 403;
    return (
      <PageShell>
        <PageHeader backTo={paths.C03} backLabel="상담 내역으로 돌아가기" />
        <ErrorView
          message={
            notFound
              ? '제작 작업을 찾을 수 없습니다.'
              : forbidden
                ? '접근 권한이 없습니다.'
                : message
          }
          onRetry={notFound || forbidden ? undefined : job.reload}
        />
      </PageShell>
    );
  }

  const detail = job.state.data;
  const backTo = generatePath(paths.C04, { roomId: detail.roomId });

  return (
    <PageShell>
      <PageHeader
        status={detail.displayStatus}
        backTo={backTo}
        backLabel="상담방으로 돌아가기"
      />
      <JobInfo job={detail} />

      {notice && (
        <p
          className={`c06-notice c06-notice--${notice.kind}`}
          role={notice.kind === 'alert' ? 'alert' : 'status'}
        >
          {notice.text}
        </p>
      )}

      <QuoteSummaryCard quote={detail.latestQuote} />
      <QuotePaymentActions
        job={detail}
        onNotice={setNotice}
        onRefresh={refreshAll}
        onPaid={() => navigate(backTo, { replace: true })}
      />
      <QuoteHistorySection state={quotes.state} onRetry={quotes.reload} />
    </PageShell>
  );
}
