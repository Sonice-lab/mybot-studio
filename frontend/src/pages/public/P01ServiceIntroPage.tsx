// P01 서비스 소개 (#25, F-ACC-001) — 비회원 공개 화면
// 서비스 설명·활용 분야·제작 절차와 진입 버튼 (비로그인 → 공통 로그인 P02)
// 버튼 "지금 제작 신청하기": 비로그인 → P02 / 고객 로그인 → C02 제작 신청 / 운영자 → 첫 화면(O01)
// 오른쪽 그림은 시안의 화면을 마크업으로 흉내 낸 장식이라 이미지 파일이 없음 (스크린리더는 건너뜀)
// 설명 문구는 설계 문서(BR-BOT-03·05, BR-REF)와 어긋나지 않는 내용만 씀
import { Link } from 'react-router';
import { useAuth } from '../../app/providers/useAuth';
import { homePath, paths } from '../../app/router/paths';
import './P01ServiceIntroPage.css';

// 예시 쇼핑몰(가상 고객사 A). 위젯이 붙은 모습을 보여 주는 용도 (#222)
const DEMO_SHOP_URL = 'https://shop-a.mybot-studio.duckdns.org';

type IconName =
  | 'cart'
  | 'cap'
  | 'landmark'
  | 'office'
  | 'doc'
  | 'code'
  | 'shield'
  | 'coins'
  | 'refund'
  | 'chat'
  | 'upload'
  | 'card'
  | 'sparkle'
  | 'review';

// 단순한 선 그림 아이콘 (색은 글자색을 따라감)
function Icon({ name }: { name: IconName }) {
  const common = {
    width: 32,
    height: 32,
    viewBox: '0 0 24 24',
    fill: 'none',
    stroke: 'currentColor',
    strokeWidth: 1.6,
    strokeLinecap: 'round' as const,
    strokeLinejoin: 'round' as const,
    'aria-hidden': true,
  };
  switch (name) {
    case 'cart':
      return (
        <svg {...common}>
          <path d="M3 4h2l2.4 10.2a1 1 0 0 0 1 .8h8.8a1 1 0 0 0 1-.8L20 8H6" />
          <circle cx="9" cy="19" r="1.4" />
          <circle cx="17" cy="19" r="1.4" />
        </svg>
      );
    case 'cap':
      return (
        <svg {...common}>
          <polygon points="12 4 2 9 12 14 22 9" />
          <path d="M6 11.5V16c0 1.5 3 3 6 3s6-1.5 6-3v-4.5" />
          <path d="M22 9v6" />
        </svg>
      );
    case 'landmark':
      return (
        <svg {...common}>
          <polygon points="12 3 2 9 22 9" />
          <path d="M3 21h18M5 9v12M9 9v12M15 9v12M19 9v12" />
        </svg>
      );
    case 'office':
      return (
        <svg {...common}>
          <rect x="5" y="3" width="10" height="18" rx="1" />
          <path d="M15 9h4v12h-4M8 7h4M8 11h4M8 15h4M10 21v-3" />
        </svg>
      );
    case 'doc':
      return (
        <svg {...common}>
          <path d="M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8z" />
          <path d="M14 3v5h5" />
          <circle cx="11" cy="14" r="2.5" />
          <path d="M13 16l2.5 2.5" />
        </svg>
      );
    case 'code':
      return (
        <svg {...common}>
          <rect x="3" y="4" width="18" height="16" rx="2" />
          <path d="M10 9l-3 3 3 3M14 9l3 3-3 3" />
        </svg>
      );
    case 'shield':
      return (
        <svg {...common}>
          <path d="M12 3l7 3v5c0 5-3 8-7 10-4-2-7-5-7-10V6z" />
          <path d="M9 12l2 2 4-4" />
        </svg>
      );
    case 'coins':
      return (
        <svg {...common}>
          <ellipse cx="12" cy="6" rx="7" ry="3" />
          <path d="M5 6v6c0 1.7 3.1 3 7 3s7-1.3 7-3V6M5 12v6c0 1.7 3.1 3 7 3s7-1.3 7-3v-6" />
        </svg>
      );
    case 'chat':
      return (
        <svg {...common}>
          <path d="M5 5h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2h-7l-4 3.5V17H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z" />
          <path d="M8 10h8M8 13h5" />
        </svg>
      );
    case 'upload':
      return (
        <svg {...common}>
          <path d="M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8z" />
          <path d="M14 3v5h5" />
          <path d="M12 17v-5M9.5 14.5L12 12l2.5 2.5" />
        </svg>
      );
    case 'card':
      return (
        <svg {...common}>
          <rect x="3" y="5" width="18" height="14" rx="2" />
          <path d="M3 10h18M7 15h4" />
        </svg>
      );
    case 'sparkle':
      return (
        <svg {...common}>
          <path d="M11 3l1.8 5.2L18 10l-5.2 1.8L11 17l-1.8-5.2L4 10l5.2-1.8z" />
          <path d="M18 15l.8 2.2L21 18l-2.2.8L18 21l-.8-2.2L15 18l2.2-.8z" />
        </svg>
      );
    case 'review':
      return (
        <svg {...common}>
          <rect x="5" y="4" width="14" height="17" rx="2" />
          <path d="M9 4V3h6v1M9 13l2 2 4-4" />
        </svg>
      );
    case 'refund':
      return (
        <svg {...common}>
          <path d="M4 12a8 8 0 0 1 14-5.3L20 9M20 4v5h-5" />
          <path d="M20 12a8 8 0 0 1-14 5.3L4 15M4 20v-5h5" />
        </svg>
      );
  }
}

const FIELDS = [
  {
    icon: 'cart',
    title: '온라인 쇼핑몰',
    text: '반품·교환 규정, 배송, 이용 방법까지 반복되는 고객 문의 해결',
  },
  {
    icon: 'cap',
    title: '학교 & 교육기관',
    text: '학사 일정, 수강 신청, 입학 전형, 강의 가이드 등 학사 안내',
  },
  {
    icon: 'landmark',
    title: '공공 & 운영기관',
    text: '시설 이용 수칙, 예약 안내, 대관 방법, 운영 시간 안내',
  },
  {
    icon: 'office',
    title: '기업 & 일반 사업자',
    text: '사내 규정, 서비스 이용 가이드, 제품 FAQ 정확한 답변',
  },
] as const;

const UPGRADES = [
  {
    icon: 'doc',
    title: '정확성',
    lead: '등록 자료 근거 답변',
    text: '지어내지 않고 오직 제출한 PDF에서만 검색',
  },
  {
    icon: 'code',
    title: '쉬운 도입',
    lead: '제작부터 설치까지 동행',
    text: '1:1 상담방, 자동 검수, 코드 한 줄 발급',
  },
  {
    icon: 'shield',
    title: '안전',
    lead: '고객별 격리 · 원문 미저장',
    text: '챗봇마다 자료를 분리하고 방문자 질문 원문은 저장하지 않아요',
  },
  {
    icon: 'coins',
    title: '공정한 비용',
    lead: '정상 답변만 1토큰 차감',
    text: '실패나 근거 없음은 0토큰, 기본 100개 지급',
  },
] as const;

const STEPS = [
  { label: '1:1 상담방 개설', icon: 'chat' },
  { label: 'PDF 자료 제출', icon: 'upload' },
  { label: '견적 및 결제', icon: 'card' },
  { label: '자동 생성·테스트', icon: 'sparkle' },
  { label: '운영자 최종 검수', icon: 'review' },
  { label: '원클릭 코드 설치', icon: 'code' },
] as const;

export function P01ServiceIntroPage() {
  const { status, me } = useAuth();
  // 로그인 상태가 확인된 경우에만 바꿈 (확인 중·오류·차단이면 비로그인과 같이 P02)
  const signedIn = status === 'authenticated' && me !== null;
  const startTo = !signedIn
    ? paths.P02
    : me.role === 'CLIENT'
      ? paths.C02
      : homePath(me.role);
  const startLabel =
    signedIn && me.role === 'ADMIN' ? '내 화면으로 가기' : '지금 제작 신청하기';

  return (
    <div className="intro">
      <div className="intro__inner">
        {/* 1. 히어로 */}
        <section
          id="intro-hero"
          className="intro__hero"
          aria-labelledby="intro-title"
        >
          <div className="intro__hero-text">
            <h1 id="intro-title" className="intro__title">
              쇼핑몰부터 교육, 공공기관까지!
              <br />
              반복되는 문의는 맞춤 AI 챗봇에게 맡기세요
            </h1>
            <p className="intro__lead">
              개발 지식 없어도 PDF 자료 한 장만 쏙 올리면,
              <br />
              1:1 상담부터 자동 검수, 설치까지 공방처럼 다정하게 함께합니다.
              <br />
              온라인 쇼핑몰, 학교·교육기관, 운영·공공기관, 기업까지 모두
              가능해요.
            </p>
            <div className="intro__actions intro__actions--hero">
              <Link className="intro__cta intro__cta--primary" to={startTo}>
                {startLabel}
              </Link>
              <a
                className="intro__cta intro__cta--accent"
                href={DEMO_SHOP_URL}
                target="_blank"
                rel="noopener noreferrer"
              >
                예시 쇼핑몰 둘러보기
              </a>
              <a className="intro__cta intro__cta--outline" href="#intro-steps">
                제작 과정 둘러보기
              </a>
            </div>
          </div>

          <div className="intro__visual" aria-hidden="true">
            <span className="intro-badge intro-badge--cap">
              <Icon name="cap" />
            </span>
            <span className="intro-badge intro-badge--gov">
              <Icon name="landmark" />
            </span>
            <span className="intro-badge intro-badge--smile">
              <svg width="26" height="26" viewBox="0 0 24 24">
                <circle cx="12" cy="12" r="11" fill="#fde68a" />
                <circle cx="8.5" cy="10" r="1.3" fill="#1f2937" />
                <circle cx="15.5" cy="10" r="1.3" fill="#1f2937" />
                <path
                  d="M7.5 14c1 2.2 3 3.2 4.5 3.2s3.5-1 4.5-3.2"
                  fill="none"
                  stroke="#1f2937"
                  strokeWidth="1.6"
                  strokeLinecap="round"
                />
              </svg>
            </span>

            {/* 노트북 화면: 분야 탭 + 안내 화면 */}
            <div className="intro-laptop">
              <div className="intro-laptop__screen">
                <div className="intro-laptop__bar">
                  <span />
                  <span />
                  <span />
                </div>
                <div className="intro-laptop__tabs">
                  <b>쇼핑몰</b>
                  <i>교육기관</i>
                  <i>운영기관</i>
                  <i>일반기업</i>
                </div>
                <div className="intro-laptop__body">
                  <div className="intro-laptop__side">
                    <i />
                    <i />
                    <i />
                    <i />
                  </div>
                  <div className="intro-laptop__main">
                    <i />
                    <i />
                    <i />
                  </div>
                </div>
              </div>
              <div className="intro-laptop__base" />
            </div>

            {/* 사람 그림 (단순한 도형) */}
            <svg
              className="intro-person intro-person--box"
              viewBox="0 0 120 150"
              width="96"
              height="120"
            >
              <rect
                x="30"
                y="56"
                width="60"
                height="70"
                rx="18"
                fill="#6366f1"
              />
              <circle cx="60" cy="34" r="17" fill="#fdd9b5" />
              <path
                d="M43 32c0-13 7-19 17-19s17 6 17 19c-4-7-10-9-17-9s-13 2-17 9z"
                fill="#1f2937"
              />
              <circle cx="54" cy="36" r="1.6" fill="#1f2937" />
              <circle cx="66" cy="36" r="1.6" fill="#1f2937" />
              <path
                d="M55 42c2 2 8 2 10 0"
                fill="none"
                stroke="#1f2937"
                strokeWidth="1.6"
                strokeLinecap="round"
              />
              <rect
                x="38"
                y="88"
                width="62"
                height="44"
                rx="4"
                fill="#d6b48a"
              />
              <rect x="64" y="88" width="10" height="44" fill="#c49a68" />
            </svg>
            <svg
              className="intro-person intro-person--wave"
              viewBox="0 0 120 150"
              width="96"
              height="120"
            >
              <rect
                x="32"
                y="58"
                width="56"
                height="80"
                rx="18"
                fill="#f97316"
              />
              <path
                d="M84 74c10-8 16-18 18-30"
                fill="none"
                stroke="#fdd9b5"
                strokeWidth="9"
                strokeLinecap="round"
              />
              <circle cx="60" cy="36" r="17" fill="#fdd9b5" />
              <path
                d="M42 38c-3-16 6-27 18-27s21 11 18 27c-3-8-8-12-18-12s-15 4-18 12z"
                fill="#1f2937"
              />
              <circle cx="54" cy="38" r="1.6" fill="#1f2937" />
              <circle cx="66" cy="38" r="1.6" fill="#1f2937" />
              <path
                d="M55 44c2 2 8 2 10 0"
                fill="none"
                stroke="#1f2937"
                strokeWidth="1.6"
                strokeLinecap="round"
              />
            </svg>

            {/* 챗봇 대화 */}
            <div className="intro-chat">
              <p className="intro-chat__ask">반품은 며칠 안에 해야 하나요?</p>
              <div className="intro-chat__row">
                <span className="intro-chat__avatar">
                  <svg width="16" height="16" viewBox="0 0 24 24" fill="none">
                    <rect
                      x="4"
                      y="7"
                      width="16"
                      height="12"
                      rx="4"
                      fill="#4f46e5"
                    />
                    <circle cx="9.5" cy="13" r="1.5" fill="#fff" />
                    <circle cx="14.5" cy="13" r="1.5" fill="#fff" />
                    <path d="M12 7V4" stroke="#4f46e5" strokeWidth="2" />
                  </svg>
                </span>
                <p className="intro-chat__answer">
                  수령 후 7일 이내 가능합니다!
                  <br />
                  <span>(출처: 반품규정.pdf p.2)</span>
                </p>
              </div>
              <p className="intro-chat__note">
                학사 일정 · 시설 대관 · 규정 안내도 척척!
              </p>
            </div>
          </div>
        </section>

        {/* 2. 활용 분야 */}
        <section
          id="intro-fields"
          className="intro__section"
          aria-labelledby="intro-fields-title"
        >
          <h2 id="intro-fields-title" className="intro__heading">
            어떤 일터든 딱 맞게, 다양한 분야에서 활약해요
          </h2>
          <p className="intro__sub">
            쇼핑몰뿐만 아니라 교육, 운영기관, 기업까지 PDF 한 장으로 든든한 맞춤
            안내를 제공합니다.
          </p>
          <ul className="intro__cards intro__cards--four">
            {FIELDS.map((field) => (
              <li key={field.title} className="intro__card intro__card--center">
                <span className="intro__icon">
                  <Icon name={field.icon} />
                </span>
                <h3 className="intro__card-title">{field.title}</h3>
                <p className="intro__card-text">{field.text}</p>
              </li>
            ))}
          </ul>
        </section>

        {/* 3. 4가지 업그레이드 */}
        <section
          id="intro-upgrades"
          className="intro__section"
          aria-labelledby="intro-upgrades-title"
        >
          <h2 id="intro-upgrades-title" className="intro__heading">
            우리 일터에 꼭 필요한 4가지 업그레이드
          </h2>
          <ul className="intro__cards intro__cards--four">
            {UPGRADES.map((item) => (
              <li key={item.title} className="intro__card intro__card--center">
                <span className="intro__icon">
                  <Icon name={item.icon} />
                </span>
                <h3 className="intro__card-title">
                  {item.title}:
                  <br />
                  {item.lead}
                </h3>
                <p className="intro__card-text">{item.text}</p>
              </li>
            ))}
          </ul>
        </section>

        {/* 4. 6단계 */}
        <section
          id="intro-steps"
          className="intro__section"
          aria-labelledby="intro-steps-title"
        >
          <h2 id="intro-steps-title" className="intro__heading">
            챗봇이 완성되는 다정한 6단계 공방 여정
          </h2>
          <ol className="intro__steps">
            {STEPS.map((step, index) => (
              <li key={step.label} className="intro__step">
                <span className="intro__step-icon" aria-hidden="true">
                  <Icon name={step.icon} />
                  <span className="intro__step-no">{index + 1}</span>
                </span>
                <span className="intro__step-label">{step.label}</span>
              </li>
            ))}
          </ol>
          <div id="intro-tokens" className="intro__cards intro__cards--two">
            <div className="intro__card intro__card--row">
              <span className="intro__icon intro__icon--small">
                <Icon name="coins" />
              </span>
              <div>
                <h3 className="intro__card-title">정상 답변 1건 = 1 토큰</h3>
                <p className="intro__card-text">
                  기본 100토큰 제공, 실패 시 미차감
                </p>
              </div>
            </div>
            <div className="intro__card intro__card--row">
              <span className="intro__icon intro__icon--small">
                <Icon name="refund" />
              </span>
              <div>
                <h3 className="intro__card-title">
                  제작이 불가능하면 환불해 드려요
                </h3>
                <p className="intro__card-text">
                  제작 불가 시 제작비 전액 환불, 유료 잔여 토큰은 비례 환불
                </p>
              </div>
            </div>
          </div>
        </section>

        {/* 5. 마무리 */}
        <section className="intro__closing" aria-labelledby="intro-closing">
          <h2 id="intro-closing" className="intro__closing-title">
            우리 쇼핑몰 · 교육 · 기관의 PDF 한 장으로 시작해보세요.
          </h2>
          <div className="intro__actions intro__actions--center">
            <Link className="intro__cta intro__cta--primary" to={startTo}>
              {startLabel}
            </Link>
            <a
              className="intro__cta intro__cta--accent"
              href={DEMO_SHOP_URL}
              target="_blank"
              rel="noopener noreferrer"
            >
              예시 쇼핑몰 둘러보기
            </a>
          </div>
        </section>
      </div>
    </div>
  );
}
