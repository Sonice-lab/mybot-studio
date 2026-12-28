import { useEffect } from 'react';

// 우리 서비스 안내 챗봇의 설치 코드 (#377). 공개 ID는 공개 값
const LOADER_SRC = 'https://mybot-studio.duckdns.org/widget/loader.js';
const PUBLIC_ID = 'edba1157-ebc0-4b37-a9ce-f6f684e3ce05';

// loader.js는 제거할 방법이 없어, 이 화면을 벗어나면 CSS로 숨김 (P01ServiceIntroPage.css)
export function useSiteWidget() {
  useEffect(() => {
    document.body.dataset.siteWidget = '';
    if (!document.querySelector(`script[data-public-id="${PUBLIC_ID}"]`)) {
      const script = document.createElement('script');
      script.src = LOADER_SRC;
      script.dataset.publicId = PUBLIC_ID;
      script.async = true;
      document.body.appendChild(script);
    }
    // 푸터가 화면에 보이는 만큼 챗봇을 위로 올려 겹치지 않게 함
    const liftAboveFooter = () => {
      const footer = document.querySelector('.app-footer');
      const overlap = footer
        ? Math.max(0, window.innerHeight - footer.getBoundingClientRect().top)
        : 0;
      document.body.style.setProperty('--site-widget-lift', `${overlap}px`);
    };
    liftAboveFooter();
    window.addEventListener('scroll', liftAboveFooter, { passive: true });
    window.addEventListener('resize', liftAboveFooter);
    return () => {
      delete document.body.dataset.siteWidget;
      window.removeEventListener('scroll', liftAboveFooter);
      window.removeEventListener('resize', liftAboveFooter);
    };
  }, []);
}
