// 서비스 소개(P01) 아이콘 모음 — 굵기·모양이 같은 선 그림만 씀 (색은 글자색을 따라감)
export type IconName =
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
  | 'review'
  | 'check'
  | 'send';

// 단순한 선 그림 아이콘 (색은 글자색을 따라감)
export function IntroIcon({
  name,
  size = 24,
}: {
  name: IconName;
  size?: number;
}) {
  const common = {
    width: size,
    height: size,
    viewBox: '0 0 24 24',
    fill: 'none',
    stroke: 'currentColor',
    strokeWidth: 1.8,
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
    case 'check':
      return (
        <svg {...common}>
          <circle cx="12" cy="12" r="9" />
          <path d="M8 12.5l2.7 2.7L16 9.5" />
        </svg>
      );
    case 'send':
      return (
        <svg {...common}>
          <path d="M12 19V5M6 11l6-6 6 6" />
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
