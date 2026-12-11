// 불러오는 중 (화면 설계 11장: 목록 로딩/빈 목록/실패 및 재시도)
export function LoadingView({
  message = '불러오는 중입니다…',
}: {
  message?: string;
}) {
  return (
    <div className="state-view" role="status" aria-live="polite">
      {message}
    </div>
  );
}
