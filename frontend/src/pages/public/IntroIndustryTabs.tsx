// P01 분야별 활용 탭 — 탭·양쪽 화살표·좌우 방향키로 바꾸면 내용이 옆으로 밀리며 바뀜
import { useRef, useState, type KeyboardEvent } from 'react';
import { ChevronIcon } from '../../shared/ui/layouts/ChevronIcon';
import { INDUSTRIES, type Industry } from './introContent';
import { IntroIcon } from './IntroIcon';

type Direction = 'next' | 'prev'; // next: 오른쪽에서 왼쪽으로 밀림

function IndustrySlide({ industry }: { industry: Industry }) {
  return (
    <>
      <div className="intro-industry__text">
        <span className="intro-industry__label">{industry.label}</span>
        <h3>{industry.title}</h3>
        <p>{industry.desc}</p>
        <a
          className="intro-button intro-button--outline"
          href={industry.demoUrl}
          target="_blank"
          rel="noopener noreferrer"
        >
          {industry.demoLabel} →
        </a>
      </div>
      <div className="intro-industry__chat">
        <p className="intro-industry__caption">답변 예시 (이어서 묻기 지원)</p>
        {industry.chat.map((turn) => (
          <div key={turn.question} className="intro-turn">
            <p className="intro-bubble intro-bubble--ask">{turn.question}</p>
            <p className="intro-bubble intro-bubble--answer">{turn.answer}</p>
          </div>
        ))}
      </div>
    </>
  );
}

export function IntroIndustryTabs() {
  const [selected, setSelected] = useState(0);
  const [leaving, setLeaving] = useState<number | null>(null); // 밀려 나가는 중인 탭
  const [direction, setDirection] = useState<Direction>('next');
  const tabRefs = useRef<(HTMLButtonElement | null)[]>([]);
  const current = INDUSTRIES[selected];

  const show = (index: number, to: Direction) => {
    if (index === selected) return;
    setLeaving(selected);
    setSelected(index);
    setDirection(to);
  };

  // 처음과 끝은 서로 이어짐
  const move = (to: Direction) => {
    const step = to === 'next' ? 1 : -1;
    const index = (selected + step + INDUSTRIES.length) % INDUSTRIES.length;
    show(index, to);
    return index;
  };

  const onKeyDown = (event: KeyboardEvent) => {
    if (event.key !== 'ArrowRight' && event.key !== 'ArrowLeft') return;
    event.preventDefault();
    const index = move(event.key === 'ArrowRight' ? 'next' : 'prev');
    tabRefs.current[index]?.focus();
  };

  return (
    <>
      <div
        className="intro-tabs"
        role="tablist"
        aria-label="활용 분야"
        onKeyDown={onKeyDown}
      >
        {INDUSTRIES.map((item, index) => (
          <button
            key={item.id}
            ref={(element) => {
              tabRefs.current[index] = element;
            }}
            type="button"
            role="tab"
            id={`intro-tab-${item.id}`}
            aria-selected={index === selected}
            aria-controls="intro-tab-panel"
            tabIndex={index === selected ? 0 : -1}
            className="intro-tabs__tab"
            onClick={() => show(index, 'next')}
          >
            <IntroIcon name={item.icon} size={18} />
            {item.label}
          </button>
        ))}
      </div>

      <div className="intro-slider">
        <button
          type="button"
          className="intro-arrow intro-arrow--prev"
          aria-label="이전 분야"
          onClick={() => move('prev')}
        >
          <span className="intro-arrow__circle">
            <ChevronIcon open={false} />
          </span>
        </button>
        <div
          id="intro-tab-panel"
          role="tabpanel"
          aria-labelledby={`intro-tab-${current.id}`}
          className={`intro-industry intro-industry--${direction}`}
        >
          {leaving !== null && (
            <div
              key={INDUSTRIES[leaving].id}
              className="intro-industry__slide intro-industry__slide--out"
              inert
            >
              <IndustrySlide industry={INDUSTRIES[leaving]} />
            </div>
          )}
          <div
            key={current.id}
            className={
              leaving === null
                ? 'intro-industry__slide'
                : 'intro-industry__slide intro-industry__slide--in'
            }
            onAnimationEnd={() => setLeaving(null)}
          >
            <IndustrySlide industry={current} />
          </div>
        </div>
        <button
          type="button"
          className="intro-arrow intro-arrow--next"
          aria-label="다음 분야"
          onClick={() => move('next')}
        >
          <span className="intro-arrow__circle">
            <ChevronIcon open={false} />
          </span>
        </button>
      </div>
    </>
  );
}
