// O03 탭 6개 (선택한 탭은 ?tab= 쿼리에 반영). 선택된 탭의 내용만 불러옴
import type { KeyboardEvent } from 'react';
import { useSearchParams } from 'react-router';
import type { AdminJobDetail } from './jobDetailApi';
import { TAB_KEYS, TAB_LABELS, parseTab, type TabKey } from './jobDetailFormat';
import { GenerationTab } from './GenerationTab';
import { HistoryTab } from './HistoryTab';
import { InspectionTab } from './InspectionTab';
import { MaterialsTab } from './MaterialsTab';
import { PaymentTab } from './PaymentTab';
import { QuoteTab } from './QuoteTab';

export function JobTabs({
  job,
  actions,
  historyVersion,
}: {
  job: AdminJobDetail;
  actions: readonly string[];
  historyVersion: number; // 업무 실행 성공 시 바뀜 → 이력 다시 조회
}) {
  const [params, setParams] = useSearchParams();
  const active = parseTab(params.get('tab'));

  const select = (key: TabKey) => {
    const next = new URLSearchParams(params);
    next.set('tab', key);
    setParams(next);
  };

  const onKeyDown = (event: KeyboardEvent<HTMLButtonElement>) => {
    const index = TAB_KEYS.indexOf(active);
    let nextIndex = -1;
    if (event.key === 'ArrowRight') nextIndex = (index + 1) % TAB_KEYS.length;
    else if (event.key === 'ArrowLeft')
      nextIndex = (index - 1 + TAB_KEYS.length) % TAB_KEYS.length;
    else if (event.key === 'Home') nextIndex = 0;
    else if (event.key === 'End') nextIndex = TAB_KEYS.length - 1;
    if (nextIndex < 0) return;
    event.preventDefault();
    select(TAB_KEYS[nextIndex]);
    document.getElementById(`o03-tab-${TAB_KEYS[nextIndex]}`)?.focus();
  };

  return (
    <section className="o03-card">
      <div role="tablist" aria-label="작업 상세 탭" className="o03-tabs">
        {TAB_KEYS.map((key) => (
          <button
            key={key}
            type="button"
            role="tab"
            id={`o03-tab-${key}`}
            aria-selected={key === active}
            aria-controls="o03-tabpanel"
            tabIndex={key === active ? 0 : -1}
            className="o03-tab"
            onClick={() => select(key)}
            onKeyDown={onKeyDown}
          >
            {TAB_LABELS[key]}
          </button>
        ))}
      </div>
      <div
        role="tabpanel"
        id="o03-tabpanel"
        aria-labelledby={`o03-tab-${active}`}
        className="o03-panel"
      >
        {active === 'materials' && <MaterialsTab job={job} />}
        {active === 'quote' && <QuoteTab job={job} actions={actions} />}
        {active === 'payment' && <PaymentTab job={job} />}
        {active === 'generation' && <GenerationTab jobId={job.id} />}
        {active === 'inspection' && <InspectionTab jobId={job.id} />}
        {active === 'history' && (
          <HistoryTab key={historyVersion} job={job} />
        )}
      </div>
    </section>
  );
}
