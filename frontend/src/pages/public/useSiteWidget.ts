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
    return () => {
      delete document.body.dataset.siteWidget;
    };
  }, []);
}
