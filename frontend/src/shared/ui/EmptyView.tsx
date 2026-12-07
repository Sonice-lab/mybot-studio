// 결과가 0건일 때
export function EmptyView({
  message = '아직 표시할 내용이 없습니다.',
}: {
  message?: string;
}) {
  return <div className="state-view">{message}</div>;
}
