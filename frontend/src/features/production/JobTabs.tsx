// O03 탭 6개 (선택한 탭은 ?tab= 쿼리에 반영). 선택된 탭의 내용만 불러옴
import type { KeyboardEvent } from 'react';
import { generatePath, Link, useSearchParams } from 'react-router';
import { paths } from '../../app/router/paths';
import type { AdminJobDetail } from './jobDetailApi';
import {
  TAB_KEYS,
  TAB_LABELS,
  hasAction,
  parseTab,
  type TabKey,
} from './jobDetailFormat';
import { GenerationTab } from './GenerationTab';
import { HistoryTab } from './HistoryTab';
import { InspectionTab } from './InspectionTab';
import { MaterialsTab } from './MaterialsTab';
import { PaymentTab } from './PaymentTab';
import { QuoteTab } from './QuoteTab';

export function JobTabs({
  job,
  actions,
  modalTab,
  onModalTabChange,
}: {
  job: AdminJobDetail;
  actions: readonly string[];
  modalTab?: TabKey;
  onModalTabChange?: (tab: TabKey) => void;
}) {
  const [params, setParams] = useSearchParams();
  const active = modalTab ?? parseTab(params.get('tab'));

  const generationPath = generatePath(paths.O07, { jobId: job.id });
  const tabLinks: Partial<
    Record<TabKey, { to: string; label: string; primary?: boolean }>
  > = {
    materials: {
      to: generatePath(paths.O05, { jobId: job.id }),
      label: '자료 검토로 이동',
    },
    payment: { to: paths.O08, label: '환불 관리로 이동' },
    generation: {
      to: generationPath,
      label: '생성 관리로 이동',
    },
    inspection: {
      to: `${generationPath}?tab=inspection#o07-tab-inspection`,
      label: '생성 관리로 이동',
    },
  };
  if (hasAction(actions, 'REGISTER_QUOTE')) {
    tabLinks.quote = {
      to: generatePath(paths.O06, { jobId: job.id }),
      label: '견적 등록',
      primary: true,
    };
  }
  const activeLink = tabLinks[active];
  const orderId = job.pendingOrder?.id ?? job.paymentSummary?.orderId;
  const paymentSearch = orderId
    ? new URLSearchParams({ jobId: job.id }).toString()
    : '';

  const select = (key: TabKey) => {
    if (onModalTabChange) {
      onModalTabChange(key);
      return;
    }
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
    <section className="o03-card o03-tabs-card">
      <div className="o03-tab-toolbar">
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
        <div className="o03-tab-actions">
          {active === 'payment' && (
            <Link className="button" to={{ pathname: orderId ? generatePath(paths.O10_DETAIL, { orderId }) : paths.O10, search: paymentSearch }}>
              결제 관리로 이동
            </Link>
          )}
          {activeLink && (
            <Link
              className={`button${activeLink.primary ? ' o03-primary' : ''}`}
              to={activeLink.to}
            >
              {activeLink.label}
            </Link>
          )}
        </div>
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
        {active === 'history' && <HistoryTab job={job} />}
      </div>
    </section>
  );
}
