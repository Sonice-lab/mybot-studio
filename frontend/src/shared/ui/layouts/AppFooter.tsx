// 공통 푸터: 왼쪽 서비스 이름·안내 · 오른쪽 링크·사업자 정보·저작권 (#228)
// 사업자 정보는 시연용 예시 값이므로 "(예시)"로 표기함. 실제 정보가 생기면 이 파일만 고침
// 링크 5개는 일반 링크(<a>). 대상 페이지(이용약관 등)는 별도 이슈(P2)라 아직 없어서
// 지금은 눌러도 이동하지 않게 막아 둠 → 페이지가 생기면 href를 실제 주소로 바꾸고 onClick을 지움

const FOOTER_LINKS = [
  '이용약관',
  '개인정보 처리방침',
  '책임의 한계와 법적 고지',
  '제휴 문의',
  '사이트맵',
];

export function AppFooter() {
  return (
    <footer className="app-footer">
      <div className="app-footer__inner">
        <div className="app-footer__left">
          <p className="app-footer__brand">MyBot Studio</p>
          <p className="app-footer__info">
            대표자: 홍길동 · 사업자 등록번호: 000-00-00000
          </p>
          <p className="app-footer__note">
            ※ 본 정보는 실제 사업자 정보가 아닙니다.
          </p>
        </div>
        <div className="app-footer__right">
          <nav aria-label="푸터 링크">
            <ul className="app-footer__links">
              {FOOTER_LINKS.map((label) => (
                <li key={label}>
                  <a
                    className="app-footer__link"
                    href="#"
                    onClick={(event) => event.preventDefault()}
                  >
                    {label}
                  </a>
                </li>
              ))}
            </ul>
          </nav>
          <p className="app-footer__info">
            주소: 부산광역시 ○○구 ○○로 00 · 문의처: contact@example.com
          </p>
          <p className="app-footer__copy">
            © {new Date().getFullYear()} MyBot Studio. All rights reserved.
          </p>
        </div>
      </div>
    </footer>
  );
}
