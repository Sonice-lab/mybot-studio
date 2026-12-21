import { useRef, useState } from 'react';
import { generatePath, useNavigate } from 'react-router';
import { useAuth } from '../../app/providers/useAuth';
import { paths } from '../../app/router/paths';
import { ApiError } from '../../shared/api/ApiError';
import { applyOrFindExistingJob } from '../../features/production/productionApi';
import '../../features/production/production.css';

const steps = [
  ['제작 상담', '운영자와 필요한 챗봇 기능과 제작 방향을 상담합니다.'],
  ['자료 제출', '상담을 통해 안내받은 제작 자료를 제출합니다.'],
  ['자료 검토', '제출한 자료를 검토하고 필요한 경우 보완합니다.'],
  ['견적 확인 및 동의', '제작 비용과 조건을 확인하고 견적에 동의합니다.'],
  ['결제', '동의한 견적을 바탕으로 제작 비용을 결제합니다.'],
  ['챗봇 제작 및 검수', '제출한 자료를 기반으로 챗봇을 제작하고 검수합니다.'],
  ['제작 완료', '제작된 챗봇을 사이트에 설치하고 관리합니다.'],
] as const;

export function C02ProductionRequestPage() {
  const navigate = useNavigate();
  const { me, status } = useAuth();
  const [pending, setPending] = useState(false);
  const [errorMessage, setErrorMessage] = useState('');
  const submitting = useRef(false);
  const canApply =
    status === 'authenticated' &&
    me?.role === 'CLIENT' &&
    me.status === 'ACTIVE';

  async function handleApply() {
    if (!canApply || submitting.current) return;
    submitting.current = true;
    setPending(true);
    setErrorMessage('');

    try {
      const job = await applyOrFindExistingJob();
      navigate(generatePath(paths.C04, { roomId: job.roomId }));
    } catch (error) {
      if (error instanceof ApiError) {
        if (error.status === 401) return;
        if (error.status === 403 && error.code === 'FORBIDDEN') {
          navigate(paths.FORBIDDEN, { replace: true });
          return;
        }
        if (error.status === 403 && error.code === 'PROFILE_REQUIRED') {
          setErrorMessage('필수정보를 입력한 후 제작 상담을 신청해 주세요.');
          return;
        }
        setErrorMessage(error.message);
      } else {
        setErrorMessage('제작 상담을 신청하지 못했습니다. 다시 시도해 주세요.');
      }
    } finally {
      submitting.current = false;
      setPending(false);
    }
  }

  return (
    <section className="production-apply">
      <header className="production-apply__header">
        <h1>제작 신청</h1>
        <p>우리 사이트에 필요한 챗봇을 운영자와 함께 만들어 보세요.</p>
      </header>

      <div className="production-apply__panel">
        <div className="production-apply__consultation">
          <div>
            <h2>제작 상담 안내</h2>
            <p>상담을 신청하면 운영자와 대화할 수 있는 상담방이 생성됩니다.</p>
            <p>진행 중인 최초 제작이 있다면 기존 상담방으로 이동합니다.</p>
          </div>
          <div className="production-apply__actions">
            {errorMessage && (
              <p className="production-apply__error" role="alert">
                {errorMessage}
              </p>
            )}
            <button
              type="button"
              className="button production-apply__button"
              disabled={!canApply || pending}
              aria-busy={pending}
              onClick={() => void handleApply()}
            >
              {pending
                ? '상담방 확인 중…'
                : errorMessage
                  ? '다시 시도'
                  : '상담하기'}
            </button>
          </div>
        </div>
        <h2>제작 진행 절차</h2>
        <div className="production-apply__step-columns">
          {[steps.slice(0, 4), steps.slice(4)].map((group, column) => (
            <ol className="production-apply__steps" start={column * 4 + 1} key={column}>
              {group.map(([title, description], index) => (
                <li key={title}>
                  <span className="production-apply__number" aria-hidden="true">
                    {column * 4 + index + 1}
                  </span>
                  <div>
                    <h3>{title}</h3>
                    <p>{description}</p>
                  </div>
                </li>
              ))}
            </ol>
          ))}
        </div>
        <div className="production-apply__information">
          <section>
            <h2>상담 전 준비사항</h2>
            <p>다음 내용을 준비하면 더욱 원활하게 상담할 수 있습니다.</p>
            <ul>
              <li>챗봇을 설치할 사이트 주소 및 서비스 소개</li>
              <li>원하는 챗봇의 용도와 주요 기능</li>
              <li>챗봇 답변에 활용할 참고 자료 및 PDF 문서</li>
            </ul>
          </section>
          <section>
            <h2>제작 비용 및 소요 기간 안내</h2>
            <dl>
              <dt>제작 비용</dt>
              <dd>요청 기능과 제출 자료 검토 후 견적을 안내합니다.</dd>
              <dt>제작 소요 기간</dt>
              <dd>제작 범위와 자료 검토 및 검수 일정에 따라 달라질 수 있습니다.</dd>
            </dl>
          </section>
        </div>
      </div>
    </section>
  );
}
