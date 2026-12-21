// 견적 등록 불가 사유 안내 (자료 보완 요청은 가능하지만 견적 등록은 불가한 경우에만 표시)
import { generatePath, Link } from 'react-router';
import { paths } from '../../app/router/paths';
import type { SubmissionView } from './jobDetailApi';
import {
  CUSTOMER_MIN,
  OUTSIDE_EXACT,
  summarizeQuestions,
} from './jobDetailFormat';

export function QuoteBlockedNotice({
  jobId,
  submission,
}: {
  jobId: string;
  submission: SubmissionView | null;
}) {
  const summary = submission ? summarizeQuestions(submission.testQuestions) : null;
  return (
    <div className="o03-note" role="note">
      <p>
        견적 등록은 활성 고객 질문 5개 이상, 모든 활성 고객 질문의 기대 페이지
        설정, 활성 범위 밖 질문 정확히 2개(기대 페이지 없음)가 충족된 경우에만
        가능합니다.
      </p>
      {summary && (
        <ul className="o03-plain-list">
          <li>
            활성 고객 질문 {summary.customerCount}개 (기준 {CUSTOMER_MIN}개
            이상)
          </li>
          <li>
            기대 페이지 설정 {summary.customerWithPages}/{summary.customerCount}
          </li>
          <li>
            활성 범위 밖 질문 {summary.outsideCount}개 (기준 {OUTSIDE_EXACT}개,
            기대 페이지 설정 {summary.outsideWithPages}개)
          </li>
        </ul>
      )}
      {submission && (
        <p>
          <Link
            className="button"
            to={generatePath(paths.O05, { jobId })}
          >
            자료 검토에서 질문 설정하기
          </Link>
        </p>
      )}
    </div>
  );
}
