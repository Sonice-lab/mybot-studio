// Google 로그인 버튼 왼쪽의 동그란 G 표시 (시안과 같은 글자 표시. 버튼 문구에 Google이 있어 화면 낭독기는 건너뜀)
import './GoogleMark.css';

export function GoogleMark() {
  return (
    <span className="google-mark" aria-hidden="true">
      G
    </span>
  );
}
