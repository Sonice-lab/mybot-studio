// 서비스 소개(P01) 문구. 시안을 따르되 실제 서비스와 다른 내용은 쓰지 않음 (BR-BOT-03, BR-TOK-01, BR-REF-01·02, SEC-11)
import type { IconName } from './IntroIcon';

// 예시 고객사 사이트 (infra/web/shops). 위젯이 설치된 모습을 직접 써 볼 수 있음
export const DEMO_SHOP_URL = 'https://shop-a.mybot-studio.duckdns.org/';
const DEMO_AGENCY_URL = 'https://agency.mybot-studio.duckdns.org/';

export interface Industry {
  id: string;
  icon: IconName;
  label: string;
  title: string;
  desc: string;
  chat: readonly { question: string; answer: string }[]; // 대화 예시 (지어낸 규정)
  demoUrl: string;
  demoLabel: string;
}

export const INDUSTRIES: readonly Industry[] = [
  {
    id: 'shop',
    icon: 'cart',
    label: '온라인 쇼핑몰',
    title: '소규모 쇼핑몰 맞춤형 | 반품·배송 반복 문의 자동화',
    desc: '자주 묻는 반품 기간(7일/14일), 왕복 배송비, 교환 절차를 쇼핑몰 규정 PDF 한 장으로 정확하게 답변합니다.',
    chat: [
      {
        question: '반품은 수령 후 며칠 안에 해야 하나요?',
        answer:
          '상품 수령 후 7일 이내에 반품 신청이 가능합니다. 추가로 궁금한 점이 있으신가요?',
      },
      {
        question: '교환 배송비는 얼마인가요?',
        answer:
          '단순 변심 교환 시 왕복 배송비 6,000원이 부과됩니다. 불량·오배송은 무료입니다.',
      },
    ],
    demoUrl: DEMO_SHOP_URL,
    demoLabel: '예시 쇼핑몰에서 직접 묻기',
  },
  {
    id: 'edu',
    icon: 'cap',
    label: '학교·교육기관',
    title: '학교·학원 맞춤형 | 학사 일정·수강 신청 즉시 안내',
    desc: '수강 신청 기간, 장학금 기준, 강의실 대관 규정 등 매 학기 반복되는 학생·학부모 문의를 즉시 해소합니다.',
    chat: [
      {
        question: '수강 정정 기간은 언제까지인가요?',
        answer:
          '개강 첫 주 금요일 오후 6시까지 학사 포털에서 정정할 수 있습니다.',
      },
      {
        question: '출석 인정 사유는 어떻게 신청하나요?',
        answer:
          '증빙 서류를 준비해 사유 발생 7일 이내에 학과 사무실로 제출해 주세요.',
      },
    ],
    demoUrl: DEMO_SHOP_URL,
    demoLabel: '예시 쇼핑몰에서 직접 묻기',
  },
  {
    id: 'gov',
    icon: 'landmark',
    label: '공공·운영기관',
    title: '공공·시설 맞춤형 | 대관·이용 수칙·민원 안내',
    desc: '시설 이용 시간, 주차 할인, 대관 신청 절차를 공고문 PDF 근거로 안내하며 근거 밖 질문은 대표번호로 연결합니다.',
    chat: [
      {
        question: '주말에도 체육관 대관이 가능한가요?',
        answer:
          '네, 토·일요일 09:00~18:00 운영하며 이용일 14일 전까지 온라인 예약이 필요합니다.',
      },
      {
        question: '취소 수수료 기준을 알려주세요.',
        answer:
          '이용일 3일 전까지는 전액 환불되며, 2일 전부터는 이용료의 20%가 공제됩니다.',
      },
    ],
    demoUrl: DEMO_AGENCY_URL,
    demoLabel: '예시 운영기관에서 직접 묻기',
  },
  {
    id: 'biz',
    icon: 'office',
    label: '기업·일반 사업자',
    title: '기업·사내 규정 맞춤형 | 서비스 FAQ·온보딩 가이드',
    desc: '제품 사용 매뉴얼, B2B 견적 절차, 사내 복지 규정을 안전하게 격리된 환경에서 24시간 응대합니다.',
    chat: [
      {
        question: '세금계산서 발행은 어떻게 요청하나요?',
        answer:
          '결제 완료 후 사업자등록증을 고객센터 메일로 보내주시면 익일 발행됩니다.',
      },
      {
        question: '해외 배송도 지원하나요?',
        answer:
          '등록된 안내 자료에 없는 내용입니다. 공식 문의처(02-000-0000)로 문의해 주세요.',
      },
    ],
    demoUrl: DEMO_SHOP_URL,
    demoLabel: '예시 쇼핑몰에서 직접 묻기',
  },
];

export const PHASES: readonly {
  tone: 'accent' | 'primary';
  title: string;
  steps: readonly { label: string; icon: IconName }[];
}[] = [
  {
    tone: 'accent',
    title: 'Phase 1. 고객과 함께 준비해요',
    steps: [
      { label: '1:1 상담방 개설', icon: 'chat' },
      { label: 'PDF 자료 제출', icon: 'upload' },
      { label: '견적 동의·결제', icon: 'card' },
    ],
  },
  {
    tone: 'primary',
    title: 'Phase 2. 공방에서 책임지고 완성해요',
    steps: [
      { label: '자동 생성·테스트', icon: 'sparkle' },
      { label: '운영자 최종 검수', icon: 'review' },
      { label: '설치 코드 발급', icon: 'code' },
    ],
  },
];

// 요금 및 토큰 (BR-TOK-01, BR-REF-01·03)
export const PRICING: readonly {
  icon: IconName;
  accent: boolean;
  title: string;
  points: readonly string[];
}[] = [
  {
    icon: 'coins',
    accent: true,
    title: '정상 답변 1건 = 1 토큰',
    points: [
      '기본 100토큰 무료 제공',
      '실패·근거 부족 시 미차감',
      '토큰 유효기간 없음',
    ],
  },
  {
    icon: 'refund',
    accent: false,
    title: '플랫폼 귀책 100% 환불 약속',
    points: [
      '제작 불가 시 제작비 전액 환불',
      '쓰지 않은 충전 건은 환불 신청 가능',
      '환불 수수료 없음',
    ],
  },
];
