// O02 제작 작업 목록 (운영자, API-03-02)
// 필터는 주소(?status=&kind=)에 둠 → 대시보드 대기 업무 카드 링크로 바로 들어올 수 있음
// 조회·이동 전용: 작업 상태 변경이나 담당자 배정은 하지 않음
import { useState } from 'react';
import { useSearchParams } from 'react-router';
import { JobDetailModal } from './O03JobDetailPage';
import { useAuth } from '../../app/providers/useAuth';
import { AdminJobListTable } from '../../features/production/AdminJobListTable';
import {
  JOB_KIND_FILTER_OPTIONS,
  JOB_STATUS_FILTER_OPTIONS,
  MULTI_STATUS_VALUE,
  QUICK_STATUS_FILTERS,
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

export function O02JobListPage() {
  const { me } = useAuth();
  const [selectedJobId, setSelectedJobId] = useState<string | null>(null);
  const [searchParams, setSearchParams] = useSearchParams();
  const { statuses, kind, tab, hasInvalid } = parseJobListFilters(searchParams);
  const mine = searchParams.get('mine') === 'true';
  const selectedStatuses = statuses.length > 0 ? statuses : tab.statuses;
  const { view, reload, loadMore, loadPrevious } = useAdminJobList(
    selectedStatuses,
    kind,
    mine ? me?.id : undefined,
  );

  const hasFilter = selectedStatuses.length > 0 || kind !== null;
  const isMulti = selectedStatuses.length > 1;
  const isWholeTab =
    selectedStatuses.length === tab.statuses.length &&
    tab.statuses.every((status) => selectedStatuses.includes(status));
  const statusOptions = JOB_STATUS_FILTER_OPTIONS.filter(
    (option) =>
      tab.statuses.length === 0 || tab.statuses.includes(option.value),
  );

  const applyFilters = (
    nextStatuses: readonly string[],
    nextKind: string | null,
    nextTab = tab.key,
  ) =>
    setSearchParams(
      toFilterSearchParams(nextStatuses, nextKind, nextTab, mine),
    );
  const resetFilters = () => {
    applyFilters(tab.statuses, null);
    reload();
  };
  const showAllJobs = () => applyFilters([], null, 'all');

  const changeStatus = (value: string) => {
    if (value === MULTI_STATUS_VALUE) return;
    applyFilters(value ? [value] : tab.statuses, kind);
  };

  return (
    <section className="o02-page">
      <header className="o02-header">
        <h1>제작</h1>
        <div className="o02-header-actions">
          <label className="o02-mine-filter">
            <input
              type="checkbox"
              checked={mine}
              disabled={!me}
              onChange={(event) =>
                setSearchParams(
                  toFilterSearchParams(
                    selectedStatuses,
                    kind,
                    tab.key,
                    event.target.checked,
                  ),
                )
              }
            />
            담당 작업만 보기
          </label>
          <button
            type="button"
            className="button"
            onClick={resetFilters}
          >
            초기화
          </button>
        </div>
      </header>

      <div className="o02-filters">
        <div className="o02-tabs" role="group" aria-label="제작 단계 필터">
          {QUICK_STATUS_FILTERS.map((quick) => (
            <button
              key={quick.key}
              type="button"
              className="o02-tab"
              aria-pressed={quick.key === tab.key}
              onClick={() => applyFilters(quick.statuses, kind, quick.key)}
            >
              {quick.label}
            </button>
          ))}
        </div>
        {statusOptions.length > 1 && (
          <label className="o02-select-label">
            상태
            <select
              value={
                isWholeTab
                  ? ''
                  : isMulti
                    ? MULTI_STATUS_VALUE
                    : (selectedStatuses[0] ?? '')
              }
              onChange={(event) => changeStatus(event.target.value)}
            >
              <option value="">전체</option>
              {isMulti && !isWholeTab && (
                <option value={MULTI_STATUS_VALUE}>
                  {multiStatusLabel(selectedStatuses)}
                </option>
              )}
              {statusOptions.map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label}
                </option>
              ))}
            </select>
          </label>
        )}
        <label className="o02-select-label">
          유형
          <select
            value={kind ?? ''}
            onChange={(event) =>
              applyFilters(selectedStatuses, event.target.value || null)
            }
          >
            <option value="">전체</option>
            {JOB_KIND_FILTER_OPTIONS.map((option) => (
              <option key={option.value} value={option.value}>
                {option.label}
              </option>
            ))}
          </select>
        </label>
      </div>

      {isMulti && !isWholeTab && (
        <p className="o02-notice" role="status">
          {statusBannerText(selectedStatuses)}
        </p>
      )}
      {hasInvalid && (
        <p className="o02-notice" role="status">
          올바르지 않은 필터 조건은 제외하고 나머지 조건으로 조회합니다.
        </p>
      )}

      {view.phase === 'loading' && (
        <div className="o02-empty">
          <LoadingView message="제작 작업 목록을 불러오는 중입니다…" />
        </div>
      )}

      {view.phase === 'error' && (
        <div className="o02-empty">
          <ErrorView
            message={view.error.message}
            onRetry={view.error.canRetry ? reload : undefined}
          />
          {view.canReset && (
            <p className="o02-state-actions">
              <button type="button" className="button" onClick={resetFilters}>
                초기화
              </button>
            </p>
          )}
        </div>
      )}

      {view.phase === 'ready' && (
        <>
          {view.items.length === 0 ? (
            <div className="o02-empty">
              <EmptyView
                message={
                  hasFilter || mine
                    ? '선택한 조건에 맞는 제작 작업이 없습니다.'
                    : '등록된 제작 작업이 없습니다.'
                }
              />
              {hasFilter && (
                <p className="o02-state-actions">
                  <button
                    type="button"
                    className="button"
                    onClick={showAllJobs}
                  >
                    전체 목록 보기
                  </button>
                </p>
              )}
            </div>
          ) : (
            <AdminJobListTable
              items={view.items}
              meId={me?.id}
              onOpenDetail={setSelectedJobId}
            />
          )}

          {(view.page > 1 || view.hasMore) && (
            <div className="o02-footer">
              {view.more === 'error' && (
                <p className="o02-error-text" role="alert">
                  제작 목록을 더 불러오지 못했습니다. 다시 시도해 주세요.
                </p>
              )}
              <nav className="o02-pagination" aria-label="제작 목록 페이지">
                <button
                  type="button"
                  className="button"
                  disabled={view.page === 1 || view.more === 'loading'}
                  onClick={loadPrevious}
                >
                  이전
                </button>
                <span>{view.page} 페이지</span>
                <button
                  type="button"
                  className="button"
                  disabled={!view.hasMore || view.more === 'loading'}
                  onClick={() => void loadMore()}
                >
                  {view.more === 'loading' ? '불러오는 중…' : '다음'}
                </button>
              </nav>
            </div>
          )}
        </>
      )}
      {selectedJobId && (
        <JobDetailModal
          key={selectedJobId}
          jobId={selectedJobId}
          onClose={() => setSelectedJobId(null)}
        />
      )}
    </section>
  );
}
