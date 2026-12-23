// 챗봇 아바타 (헤더·챗봇 말풍선 공통). 옆에 이름·문구가 있어 화면 낭독기는 읽지 않음
// ?inline: 이미지를 widget-frame.js 안에 넣음 → 따로 받을 파일이 없어 로컬(Spring)·운영(Nginx) 설정을 바꾸지 않아도 되고
// 위젯 CSP(img-src 'self' data:)도 그대로 통과
import botAvatarUrl from '../assets/bot-avatar.webp?inline';

export function BotAvatar() {
  return (
    <span className="rw-avatar" aria-hidden="true">
      <img src={botAvatarUrl} alt="" />
    </span>
  );
}
