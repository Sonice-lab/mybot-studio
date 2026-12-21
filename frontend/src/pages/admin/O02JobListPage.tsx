// O02 제작 작업 목록 (운영자, API-03-02)
// 필터는 주소(?status=&kind=)에 둠 → 대시보드 대기 업무 카드 링크로 바로 들어올 수 있음
// 조회·이동 전용: 작업 상태 변경이나 담당자 배정은 하지 않음
import { useSearchParams } from 'react-router';
import { useAuth } from '../../app/providers/useAuth';
import { AdminJobListTable } from '../../features/production/AdminJobListTable';
import {
  JOB_KIND_FILTER_OPTIONS,
  JOB_STATUS_FILTER_OPTIONS,
  MULTI_STATUS_VALUE,
  QUICK_STATUS_FILTERS,
  isQuickFilterActive,
  multiStatusLabel,
  parseJobListFilters,
  statusBannerText,
  toFilterSearchParams,
} from '../../features/production/adminJobListFormat';
import { useAdminJobList } from '../../features/production/useAdminJobList';
import '../../features/production/adminJobList.css';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { SubmitButton } from '../../shared/ui/SubmitButton';

export function O02JobListPage() {
  const { me } = useAuth();
  const [searchParams, setSearchParams] = useSearchParams();
  const { statuses, kind, hasInvalid } = parseJobListFilters(searchParams);
  const { view, reload, loadMore } = useAdminJobList(statuses, kind);

  const hasFilter = statuses.length > 0 || kind !== null;
  const isMulti = statuses.length > 1;

  const applyFilters = (nextStatuses: readonly string[], nextKind: string | null) =>
    setSearchParams(toFilterSearchParams(nextStatuses, nextKind));
  const resetFilters = () => setSearchParams(new URLSearchParams());

  const changeStatus = (value: string) => {
    if (value === MULTI_STATUS_VALUE) return;
    applyFilters(value ? [value] : [], kind);
  };

  return (
    <section className="o02-page">
      <header className="o02-header">
        <div>
          <h1>제작</h1>
          <p className="o02-subtitle">
            전체 제작 작업을 상태·유형별로 조회하고 작업 상세나 상담방으로
            이동할 수 있습니다.
          </p>
        </div>
        <button
          type="button"
          className="button"
          disabled={view.phase === 'loading'}
          onClick={reload}
        >
          새로고침
        </button>
      </header>

      <div className="o02-filters">
        <div className="o02-chips" role="group" aria-label="빠른 필터">
          {QUICK_STATUS_FILTERS.map((quick) => (
            <button
              key={quick.key}
              type="button"
              className="o02-chip"
              aria-pressed={isQuickFilterActive(quick, statuses)}
              onClick={() => applyFilters(quick.statuses, kind)}
            >
              {quick.label}
            </button>
          ))}
        </div>
        <label className="o02-select-label">
          상태
          <select
            value={isMulti ? MULTI_STATUS_VALUE : (statuses[0] ?? '')}
            onChange={(event) => changeStatus(event.target.value)}
          >
            <option value="">전체</option>
            {isMulti && (
              <option value={MULTI_STATUS_VALUE}>
                {multiStatusLabel(statuses)}
              </option>
            )}
            {JOB_STATUS_FILTER_OPTIONS.map((option) => (
              <option key={option.value} value={option.value}>
                {option.label}
              </option>
            ))}
          </select>
        </label>
        <label className="o02-select-label">
          유형
          <select
            value={kind ?? ''}
            onChange={(event) => applyFilters(statuses, event.target.value || null)}
          >
            <option value="">전체</option>
            {JOB_KIND_FILTER_OPTIONS.map((option) => (
              <option key={option.value} value={option.value}>
                {option.label}
              </option>
            ))}
          </select>
        </label>
        {hasFilter && (
          <button type="button" className="button" onClick={resetFilters}>
            필터 초기화
          </button>
        )}
      </div>

      {isMulti && (
        <p className="o02-notice" role="status">
          {statusBannerText(statuses)}
        </p>
      )}
      {hasInvalid && (
        <p className="o02-notice" role="status">
          일부 올바르지 않은 필터 조건이 제외되어 전체 목록을 표시합니다.
        </p>
      )}

      {view.phase === 'loading' && (
        <LoadingView message="제작 작업 목록을 불러오는 중입니다…" />
      )}

      {view.phase === 'error' && (
        <>
          <ErrorView
            message={view.error.message}
            onRetry={view.error.canRetry ? reload : undefined}
          />
          {view.canReset && (
            <p className="o02-state-actions">
              <button type="button" className="button" onClick={resetFilters}>
                필터 초기화
              </button>
            </p>
          )}
        </>
      )}

      {view.phase === 'ready' && (
        <>
          {view.items.length === 0 ? (
            <>
              <EmptyView
                message={
                  hasFilter
                    ? '선택한 조건에 맞는 제작 작업이 없습니다.'
                    : '등록된 제작 작업이 없습니다.'
                }
              />
              {hasFilter && (
                <p className="o02-state-actions">
                  <button type="button" className="button" onClick={resetFilters}>
                    전체 목록 보기
                  </button>
                </p>
              )}
            </>
          ) : (
            <AdminJobListTable items={view.items} meId={me?.id} />
          )}

          {view.hasMore && (
            <div className="o02-footer">
              {view.more === 'error' && (
                <p className="o02-error-text" role="alert">
                  제작 목록을 더 불러오지 못했습니다. 다시 시도해 주세요.
                </p>
              )}
              <SubmitButton
                type="button"
                className="button"
                pending={view.more === 'loading'}
                pendingText="불러오는 중…"
                onClick={() => void loadMore()}
              >
                더 보기
              </SubmitButton>
            </div>
          )}
        </>
      )}
    </section>
  );
}
