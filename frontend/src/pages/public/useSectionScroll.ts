// 서비스 소개(P01) 구역 이동: 주소의 #구역으로 스크롤한 뒤 도착하면서 한 번 부드럽게 튕김
// - 헤더 메뉴, 작업 화면의 이용 안내 메뉴, 주소 직접 입력이 모두 같은 효과를 씀
// - 휠·트랙패드로 스크롤하면 다음(이전) 구역까지 같은 효과로 이동. 터치 화면은 기본 스크롤 그대로
// - 이동 중에 터치·클릭·키보드를 쓰면 바로 멈춤 (사용자 조작이 먼저)
// - 움직임 줄이기를 설정한 사용자는 효과 없이 바로 이동
import { useEffect } from 'react';
import { useLocation } from 'react-router';

const BOUNCE_HEIGHT = 22; // 튕기는 높이 (px)
const BOUNCE_MS = 950;
const CANCEL_EVENTS = ['touchstart', 'keydown', 'pointerdown'] as const;

const WHEEL_MIN_WIDTH = 861; // 헤더 메뉴가 보이는 폭부터 구역 단위로 이동
const WHEEL_GAP_MS = 150; // 이 시간 동안 휠이 없으면 새 스크롤로 봄
const TALL_MARGIN = 48; // 구역이 화면보다 이만큼 넘게 길면 끝까지는 기본 스크롤 (구역 안쪽 여백과 같은 값)

// 천천히 출발해 빠르게 지나고 부드럽게 멈춤
const easeInOut = (t: number) =>
  t < 0.5 ? 4 * t ** 3 : 1 - (2 - 2 * t) ** 3 / 2;

const prefersReducedMotion = () =>
  window.matchMedia('(prefers-reduced-motion: reduce)').matches;

let stopMoving: (() => void) | null = null; // 이동 중이면 멈추는 함수

const jump = (top: number) => window.scrollTo({ top, behavior: 'instant' });

const headerHeight = () =>
  document.querySelector('.app-header')?.getBoundingClientRect().height ?? 0;

// 구역이 헤더 바로 아래에 오는 스크롤 위치
const sectionTop = (section: Element) =>
  Math.max(
    0,
    Math.min(
      section.getBoundingClientRect().top + window.scrollY - headerHeight(),
      document.documentElement.scrollHeight - window.innerHeight,
    ),
  );

function scrollWithBounce(section: Element): () => void {
  stopMoving?.();
  const targetTop = () => sectionTop(section);

  const from = window.scrollY;
  const to = targetTop();
  const distance = to - from;
  if (Math.abs(distance) < 2 || prefersReducedMotion()) {
    jump(to);
    return () => {};
  }

  // 멀수록 조금 오래 (0.65~0.9초)
  const moveMs = Math.min(900, 650 + Math.abs(distance) * 0.1);
  const bounceFrom = moveMs * 0.8; // 멈추기 직전에 이어서 튕겨야 끊겨 보이지 않음
  const height = Math.min(BOUNCE_HEIGHT, Math.abs(distance) / 4);
  const startedAt = performance.now();
  let frame = 0;

  const stop = () => {
    cancelAnimationFrame(frame);
    if (stopMoving === stop) stopMoving = null;
    CANCEL_EVENTS.forEach((name) => window.removeEventListener(name, stop));
  };

  const tick = (now: number) => {
    const elapsed = now - startedAt;
    if (elapsed >= bounceFrom + BOUNCE_MS) {
      jump(targetTop());
      stop();
      return;
    }
    const move = easeInOut(Math.min(1, Math.max(0, elapsed / moveMs)));
    const bounce = Math.max(0, (elapsed - bounceFrom) / BOUNCE_MS);
    // 온 방향으로 한 번 살짝 떠올랐다가 더 천천히 내려앉음. 시작과 끝의 속도가 0이라 부드러움
    const lift = height * Math.sin(Math.PI * bounce ** 0.8) ** 2;
    jump(from + distance * move - Math.sign(distance) * lift);
    frame = requestAnimationFrame(tick);
  };

  CANCEL_EVENTS.forEach((name) =>
    window.addEventListener(name, stop, { passive: true }),
  );
  frame = requestAnimationFrame(tick);
  stopMoving = stop;
  return stop;
}

// 스크롤 방향의 다음 구역. 기본 스크롤에 맡길 때는 null
function findNextSection(down: boolean): Element | null {
  const sections = [...document.querySelectorAll('.intro__section')];
  const y = window.scrollY;
  if (!down) {
    return sections.findLast((section) => sectionTop(section) < y - 2) ?? null;
  }
  // 화면보다 긴 구역은 아래쪽 내용을 다 보고 나서 넘어감
  const current = sections.findLast((section) => sectionTop(section) <= y + 2);
  const hidden =
    (current?.getBoundingClientRect().bottom ?? 0) - window.innerHeight;
  if (hidden > TALL_MARGIN) return null;
  return sections.find((section) => sectionTop(section) > y + 2) ?? null;
}

function listenWheel(): () => void {
  let lastAt = 0;
  let lastSize = 0;
  let waiting = false; // 구역 이동 뒤, 손을 뗀 트랙패드의 남은 스크롤을 거르는 중

  const onWheel = (event: WheelEvent) => {
    if (
      event.ctrlKey || // 화면 확대·축소
      Math.abs(event.deltaY) <= Math.abs(event.deltaX) ||
      window.innerWidth < WHEEL_MIN_WIDTH ||
      prefersReducedMotion()
    ) {
      return;
    }
    const size = Math.abs(event.deltaY) * (event.deltaMode === 0 ? 1 : 40);
    const isNew =
      event.timeStamp - lastAt > WHEEL_GAP_MS ||
      (size >= 40 && size >= lastSize); // 남은 스크롤은 점점 작아짐
    lastAt = event.timeStamp;
    lastSize = size;

    if (stopMoving || (waiting && !isNew)) {
      event.preventDefault();
      return;
    }
    waiting = false;
    const next = findNextSection(event.deltaY > 0);
    if (!next) return;
    event.preventDefault();
    waiting = true;
    scrollWithBounce(next);
  };

  window.addEventListener('wheel', onWheel, { passive: false });
  return () => {
    window.removeEventListener('wheel', onWheel);
    stopMoving?.();
  };
}

export function useSectionScroll() {
  const { hash, key } = useLocation();
  // key: 같은 메뉴를 다시 눌러도 다시 이동하도록 함
  useEffect(() => {
    if (!hash) return;
    const section = document.getElementById(hash.slice(1));
    if (!section) return;
    section.focus({ preventScroll: true }); // 키보드·화면 낭독기도 그 구역부터 이어서 읽게
    return scrollWithBounce(section);
  }, [hash, key]);

  useEffect(() => listenWheel(), []);
}
