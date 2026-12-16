// 챗봇 통합 관리 탭 (화면 설계 C07: 개요 C07 · 설치·도메인 C08 · 토큰 C09)
// P1 탭(PDF 교체 C13·표시 설정 C15)은 1차 범위가 아니라 없음
import { generatePath, NavLink } from 'react-router';
import { paths } from '../../app/router/paths';

export function BotTabs({ botId }: { botId: string }) {
  const tabs = [
    { label: '개요', to: generatePath(paths.C07, { botId }), end: true },
    { label: '설치·도메인', to: generatePath(paths.C08, { botId }) },
    { label: '토큰', to: generatePath(paths.C09, { botId }) },
  ];
  return (
    <nav className="bot-tabs" aria-label="챗봇 관리 메뉴">
      {tabs.map((tab) => (
        <NavLink
          key={tab.to}
          to={tab.to}
          end={tab.end}
          className={({ isActive }) =>
            isActive
              ? 'bot-tabs__link bot-tabs__link--active'
              : 'bot-tabs__link'
          }
        >
          {tab.label}
        </NavLink>
      ))}
    </nav>
  );
}
