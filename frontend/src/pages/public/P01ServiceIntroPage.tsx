// P01 서비스 소개 (#25, F-ACC-001) — 비회원 공개 화면
// 주 버튼: 비로그인 → P02 로그인 / 고객 → C02 제작 신청 / 운영자 → 첫 화면(O01)
// 헤더 메뉴의 네 구역은 각각 화면을 꽉 채움. 이동 효과는 useSectionScroll, 문구는 introContent
import type { ReactNode } from 'react';
import { Link } from 'react-router';
import { useAuth } from '../../app/providers/useAuth';
import { homePath, paths } from '../../app/router/paths';
import { GoogleMark } from '../../shared/ui/GoogleMark';
import { DEMO_SHOP_URL, PHASES, PRICING } from './introContent';
import { IntroIcon, type IconName } from './IntroIcon';
import { IntroIndustryTabs } from './IntroIndustryTabs';
import { useSectionScroll } from './useSectionScroll';
import { useSiteWidget } from './useSiteWidget';
import './P01ServiceIntroPage.css';

// 첫 화면 오른쪽: 고객사 사이트에 위젯이 열린 모습 (장식이라 화면 낭독기는 건너뜀)
function WidgetPreview() {
  return (
    <div className="intro-preview" aria-hidden="true">
      <div className="intro-preview__bar">
        <span className="intro-preview__dots">
          <i />
          <i />
          <i />
        </span>
        <span className="intro-preview__url">
          shop-a.mybot-studio.duckdns.org
        </span>
      </div>
      <div className="intro-preview__body">
        <div className="intro-preview__site">
          <div className="intro-preview__shop">
            <IntroIcon name="cart" size={28} />
            고객사 쇼핑몰 화면
          </div>
          <p className="intro-preview__note">
            <IntroIcon name="doc" size={16} />
            PDF 근거 기반 답변
          </p>
          <p className="intro-preview__note intro-preview__note--accent">
            <IntroIcon name="chat" size={16} />
            근거 외 질문은 공식 문의처 안내
          </p>
        </div>
        <div className="intro-widget">
          <div className="intro-widget__header">
            <img src="/mybot-logo.png" alt="" />
            <b>알파몰 안내봇</b>
            <span>운영 중</span>
          </div>
          <p className="intro-bubble intro-bubble--ask">
            반품은 수령 후 며칠 안에 해야 하나요?
          </p>
          <p className="intro-bubble intro-bubble--answer">
            수령 후 7일 이내에 신청하실 수 있습니다. 추가로 궁금한 점이
            있으신가요?
          </p>
          <p className="intro-bubble intro-bubble--ask">
            교환 배송비는 얼마인가요?
          </p>
          <p className="intro-bubble intro-bubble--answer">
            단순 변심 교환 시 왕복 배송비 6,000원이 부과됩니다.
          </p>
          <div className="intro-widget__input">
            <span>궁금한 점을 입력하세요...</span>
            <i>
              <IntroIcon name="send" size={14} />
            </i>
          </div>
        </div>
      </div>
    </div>
  );
}

function UpgradeCard({
  icon,
  accent = false,
  title,
  text,
  children,
}: {
  icon: IconName;
  accent?: boolean;
  title: string;
  text: string;
  children: ReactNode;
}) {
  return (
    <li className="intro-card">
      <div className="intro-card__head">
        <span
          className={accent ? 'intro-icon intro-icon--accent' : 'intro-icon'}
        >
          <IntroIcon name={icon} size={20} />
        </span>
        <h3>{title}</h3>
      </div>
      <p>{text}</p>
      {children}
    </li>
  );
}

export function P01ServiceIntroPage() {
  useSectionScroll();
  useSiteWidget();
  const { status, me } = useAuth();
  // 로그인 상태가 확인된 경우에만 바꿈 (확인 중·오류·차단이면 비로그인과 같이 P02)
  const signedIn = status === 'authenticated' && me !== null;
  const startTo = !signedIn
    ? paths.P02
    : me.role === 'CLIENT'
      ? paths.C02
      : homePath(me.role);
  const signedInLabel = !signedIn
    ? null
    : me.role === 'ADMIN'
      ? '내 화면으로 가기'
      : '지금 제작 신청하기';

  return (
    <div className="intro">
      {/* 1. 서비스 소개 */}
      <section
        id="intro-hero"
        tabIndex={-1}
        className="intro__section intro__section--hero"
        aria-labelledby="intro-title"
      >
        <div className="intro__inner intro__inner--wide intro-hero">
          <div>
            <p className="intro-hero__badge">쇼핑몰부터 교육, 공공기관까지!</p>
            <h1 id="intro-title">
              반복되는 문의는
              <br />
              맞춤 AI 챗봇에게 맡기세요
            </h1>
            <p className="intro-hero__lead">
              개발 지식 없어도 PDF 자료 한 장만 쏙 올리면,
              <br />
              1:1 상담부터 자동 테스트·운영자 검수, 설치까지 공방처럼 다정하게
              함께합니다.
            </p>
            <div className="intro-actions">
              <Link className="intro-button intro-button--primary" to={startTo}>
                {signedInLabel ?? (
                  <>
                    <GoogleMark />
                    Google 로그인 후 무료 상담 받기
                  </>
                )}
              </Link>
              <a
                className="intro-button intro-button--outline"
                href={DEMO_SHOP_URL}
                target="_blank"
                rel="noopener noreferrer"
              >
                예시 쇼핑몰 체험하기 →
              </a>
            </div>
            <ul className="intro-hero__points">
              <li>
                <IntroIcon name="check" size={18} />
                등록한 PDF 자료에 근거한 답변
              </li>
              <li>
                <IntroIcon name="check" size={18} />
                방문자 대화 원문 미저장
              </li>
            </ul>
          </div>
          <WidgetPreview />
        </div>
      </section>

      {/* 2. 분야별 활용 */}
      <section
        id="intro-fields"
        tabIndex={-1}
        className="intro__section intro__section--white"
        aria-labelledby="intro-fields-title"
      >
        <div className="intro__inner">
          <header className="intro__heading">
            <h2 id="intro-fields-title">
              어떤 일터든 딱 맞게, 분야별 맞춤 활용
            </h2>
            <p>
              쇼핑몰, 교육기관, 공공기관, 기업까지 PDF 한 장으로 든든한 맞춤
              안내를 제공합니다.
            </p>
          </header>
          <IntroIndustryTabs />
        </div>
      </section>

      {/* 3. 4대 업그레이드 */}
      <section
        className="intro__section"
        aria-labelledby="intro-upgrades-title"
      >
        <div className="intro__inner">
          <header className="intro__heading">
            <h2 id="intro-upgrades-title">
              우리 일터에 꼭 필요한 4대 업그레이드
            </h2>
          </header>
          <ul className="intro-cards">
            <UpgradeCard
              icon="doc"
              title="정확성: 등록 자료 근거 답변"
              text="지어내지 않고 제출한 PDF에서만 검색합니다. 근거가 없으면 공식 문의처로 정직하게 안내합니다."
            >
              <p className="intro-card__example">
                근거 외 질문 시: <b>“공식 문의처(02-000-0000)로 안내합니다”</b>
              </p>
            </UpgradeCard>
            <UpgradeCard
              icon="code"
              accent
              title="쉬운 도입: 상담부터 설치까지 동행"
              text="1:1 상담 후 자료만 내면 제작·검수 완료. 완성된 챗봇은 코드 한 줄로 바로 적용합니다."
            >
              <code className="intro-card__example">
                {'<script src="…/widget/loader.js" data-public-id="…" async>'}
              </code>
            </UpgradeCard>
            <UpgradeCard
              icon="shield"
              title="안전: 고객별 격리 · 대화 원문 미저장"
              text="철저한 데이터 격리로 다른 고객사 자료가 섞이지 않으며, 방문자 대화 원문은 서버에 저장하지 않습니다."
            >
              <ul className="intro-chips">
                <li>고객사별 독립 격리</li>
                <li>허용 도메인 전용 작동</li>
              </ul>
            </UpgradeCard>
            <UpgradeCard
              icon="coins"
              accent
              title="공정한 비용: 정상 답변만 1토큰 차감"
              text="실패나 근거 없음은 0토큰. 정상 답변에만 1토큰을 차감하며 승인 시 기본 100개를 무료 지급합니다."
            >
              <ul className="intro-chips">
                <li className="intro-chips__primary">정상 답변 = 1 토큰</li>
                <li className="intro-chips__success">실패/오류 = 0 토큰</li>
              </ul>
            </UpgradeCard>
          </ul>
        </div>
      </section>

      {/* 4. 제작 과정 */}
      <section
        id="intro-steps"
        tabIndex={-1}
        className="intro__section intro__section--white"
        aria-labelledby="intro-steps-title"
      >
        <div className="intro__inner">
          <header className="intro__heading">
            <h2 id="intro-steps-title">
              챗봇이 완성되는 다정한 6단계 공방 여정
            </h2>
          </header>
          <div className="intro-phases">
            {PHASES.map((phase, phaseIndex) => (
              <section
                key={phase.title}
                className={`intro-phase intro-phase--${phase.tone}`}
              >
                <h3>{phase.title}</h3>
                <ol start={phaseIndex * 3 + 1}>
                  {phase.steps.map((step, index) => (
                    <li key={step.label}>
                      <span className="intro-phase__no" aria-hidden="true">
                        {phaseIndex * 3 + index + 1}
                      </span>
                      <IntroIcon name={step.icon} size={28} />
                      {step.label}
                    </li>
                  ))}
                </ol>
              </section>
            ))}
          </div>
        </div>
      </section>

      {/* 5. 요금 및 토큰 */}
      <section
        id="intro-tokens"
        tabIndex={-1}
        className="intro__section"
        aria-labelledby="intro-tokens-title"
      >
        <div className="intro__inner">
          <header className="intro__heading">
            <h2 id="intro-tokens-title">요금 및 토큰</h2>
            <p>
              정상 답변에만 토큰을 쓰고, 제작이 불가능하면 제작비를
              돌려드립니다.
            </p>
          </header>
          <ul className="intro-cards">
            {PRICING.map((item) => (
              <li key={item.title} className="intro-card intro-card--pricing">
                <span
                  className={
                    item.accent
                      ? 'intro-icon intro-icon--large intro-icon--accent'
                      : 'intro-icon intro-icon--large'
                  }
                >
                  <IntroIcon name={item.icon} size={28} />
                </span>
                <h3>{item.title}</h3>
                <ul className="intro-checks">
                  {item.points.map((point) => (
                    <li key={point}>
                      <IntroIcon name="check" size={18} />
                      {point}
                    </li>
                  ))}
                </ul>
              </li>
            ))}
          </ul>
          <div className="intro-closing">
            <h2>우리 쇼핑몰·교육·기관의 PDF 한 장으로 시작해보세요.</h2>
            <div className="intro-actions intro-actions--center">
              <Link className="intro-button intro-button--primary" to={startTo}>
                {signedInLabel ?? (
                  <>
                    <GoogleMark />
                    Google 계정으로 무료 상담 신청
                  </>
                )}
              </Link>
              <a
                className="intro-button intro-button--outline"
                href={DEMO_SHOP_URL}
                target="_blank"
                rel="noopener noreferrer"
              >
                예시 쇼핑몰 체험하기 →
              </a>
            </div>
          </div>
        </div>
      </section>
    </div>
  );
}
