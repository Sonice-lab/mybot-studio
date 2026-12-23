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
  registrationGuide = false,
}: {
  jobId: string;
  submission: SubmissionView | null;
  registrationGuide?: boolean;
}) {
  const summary = submission ? summarizeQuestions(submission.testQuestions) : null;
  return (
    <div className="o03-note" role="note">
      {registrationGuide ? (
        <>
          <p>견적 등록을 진행하려면 아래 테스트 질문 등록 기준을 충족해야 합니다.</p>
          <p>테스트 질문 등록 기준</p>
          <ul className="o03-plain-list">
            <li>활성화된 고객 질문 {CUSTOMER_MIN}개 이상</li>
            <li>고객 질문에 대한 기대 페이지 등록</li>
            <li>활성화된 범위 외 질문 {OUTSIDE_EXACT}개</li>
          </ul>
          <p className="o06-muted">
            테스트 질문 기준 충족 시에도 견적 등록이 불가능하다면 작업 상세에서 기존
            견적 및 결제 상태를 확인해주세요
          </p>
        </>
      ) : (
        <>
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
        </>
      )}
      {submission && !registrationGuide && (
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
