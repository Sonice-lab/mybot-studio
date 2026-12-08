// 불러오기 실패 + 재시도 버튼
interface ErrorViewProps {
  message?: string;
  onRetry?: () => void;
}

export function ErrorView({
  message = '문제가 발생했습니다.',
  onRetry,
}: ErrorViewProps) {
  return (
    <div className="state-view" role="alert">
      <p>{message}</p>
      {onRetry && (
        <button type="button" className="button" onClick={onRetry}>
          다시 시도
        </button>
      )}
    </div>
  );
}
