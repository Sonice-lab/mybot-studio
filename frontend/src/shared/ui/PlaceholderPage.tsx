// 아직 구현 전인 화면의 빈 자리 (#27). 담당자는 자기 화면 파일에서 이 컴포넌트를 지우고 화면을 채움
interface PlaceholderPageProps {
  screenId: string; // 화면 ID (docs/screens.md 3장)
  title: string;
  issue?: string; // 채울 이슈 (정해진 화면만)
}

export function PlaceholderPage({
  screenId,
  title,
  issue,
}: PlaceholderPageProps) {
  return (
    <section className="placeholder">
      <p className="placeholder__id">{screenId}</p>
      <h1>{title}</h1>
      <p>아직 구현 전인 화면입니다.{issue && ` 담당: ${issue}`}</p>
    </section>
  );
}
