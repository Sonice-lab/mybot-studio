// 비담당 운영자용 테스트 질문 목록 (읽기 전용)
import { pagesText } from '../knowledge/knowledgeFormat';
import type { SubmissionView } from './jobDetailApi';
import { questionKindLabel, summarizeQuestions } from './jobDetailFormat';

export function ReadOnlyQuestionList({
  submission,
}: {
  submission: SubmissionView | null;
}) {
  if (!submission) {
    return <p className="o05-muted">제출된 자료가 없어 테스트 질문이 없습니다.</p>;
  }
  const summary = summarizeQuestions(submission.testQuestions);
  return (
    <>
      <p>
        활성 고객 질문 {summary.customerCount}개 · 기대 페이지 설정{' '}
        {summary.customerWithPages}개 · 활성 범위 밖 질문 {summary.outsideCount}개
      </p>
      {submission.testQuestions.length === 0 ? (
        <p className="o05-muted">등록된 테스트 질문이 없습니다.</p>
      ) : (
        <ul className="o05-plain-list">
          {submission.testQuestions.map((question) => (
            <li key={question.id}>
              <span className="o05-muted">
                [{questionKindLabel(question.kind)}
                {question.enabled ? '' : ' · 사용 안 함'}]
              </span>{' '}
              {question.text}
              {question.kind === 'CUSTOMER' && (
                <span className="o05-muted">
                  {' '}
                  (기대 페이지 {pagesText(question.expectedPages)})
                </span>
              )}
            </li>
          ))}
        </ul>
      )}
    </>
  );
}
