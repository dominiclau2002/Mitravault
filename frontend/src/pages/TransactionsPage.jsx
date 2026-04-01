import { useCallback, useEffect, useMemo, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import Alert from '../components/feedback/Alert';
import Pagination from '../components/common/Pagination';
import Button from '../components/common/Button';
import TransactionFilters from '../features/transactions/TransactionFilters';
import TransactionsTable from '../features/transactions/TransactionsTable';
import TransactionGlobeView from '../features/transactions/TransactionGlobeView';
import useAuth from '../hooks/useAuth';
import { DEFAULT_PAGE_SIZE } from '../utils/constants';
import { getTransactionGlobalView, listTransactions } from '../services/transactionService';
import { formatDate, formatRiskLabel, formatTransactionStatus, formatTransactionType } from '../utils/formatters';

const baseFilters = {
  clientId: '',
  type: 'all',
  status: 'all',
  riskLevel: 'all',
  dateFrom: '',
  dateTo: '',
  minAmount: '',
  maxAmount: '',
};

const VIEW_TABS = [
  { key: 'table', label: 'Table View' },
  { key: 'global', label: 'Global View' },
];
const GLOBAL_VIEW_TOOLTIP_TEXT =
  'Observe where your clients are making their deposits and withdrawals from. Spot suspicious transactions in one glance.';

const filterKeys = Object.keys(baseFilters);

const hasFilterChanges = (left, right) =>
  filterKeys.some((key) => String(left[key] ?? '') !== String(right[key] ?? ''));

function TransactionsPage() {
  const { user } = useAuth();
  const [searchParams] = useSearchParams();
  const accountIdFromQuery = searchParams.get('accountId') || '';

  const initialFilters = useMemo(
    () => ({
      ...baseFilters,
      clientId: searchParams.get('clientId') || '',
    }),
    [searchParams]
  );

  const [activeView, setActiveView] = useState('table');
  const [filters, setFilters] = useState(initialFilters);
  const [appliedFilters, setAppliedFilters] = useState(initialFilters);
  const [accountIdFilter, setAccountIdFilter] = useState(accountIdFromQuery);
  const [sortBy, setSortBy] = useState('date');
  const [sortDirection, setSortDirection] = useState('asc');
  const [transactions, setTransactions] = useState([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(1);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [globeLoading, setGlobeLoading] = useState(false);
  const [globeError, setGlobeError] = useState('');
  const [globeViewData, setGlobeViewData] = useState({
    bank: null,
    terrain: null,
    summary: null,
    items: [],
    total: 0,
  });
  const [showClientPanel, setShowClientPanel] = useState(true);
  const [clientPanelQuery, setClientPanelQuery] = useState('');
  const [selectedClientIds, setSelectedClientIds] = useState([]);
  const [lastUpdatedAt, setLastUpdatedAt] = useState(null);
  const [showFilters, setShowFilters] = useState(Boolean(initialFilters.clientId || accountIdFromQuery));
  const pendingChanges = useMemo(
    () => hasFilterChanges(filters, appliedFilters),
    [filters, appliedFilters]
  );

  const globeClientIds = useMemo(() => {
    const ids = new Set();
    (globeViewData?.items || []).forEach((flow) => {
      const value = String(flow?.clientId || '').trim();
      if (value) {
        ids.add(value);
      }
    });
    return Array.from(ids).sort((a, b) => a.localeCompare(b, undefined, { numeric: true, sensitivity: 'base' }));
  }, [globeViewData?.items]);

  useEffect(() => {
    if (activeView !== 'global') {
      return;
    }

    setSelectedClientIds((previous) => {
      if (!globeClientIds.length) {
        return [];
      }

      if (!previous.length) {
        return globeClientIds;
      }

      const filtered = previous.filter((id) => globeClientIds.includes(id));
      return filtered.length ? filtered : globeClientIds;
    });
  }, [activeView, globeClientIds]);

  const filteredGlobeFlows = useMemo(() => {
    if (!selectedClientIds.length) {
      return globeViewData.items;
    }
    const selected = new Set(selectedClientIds);
    return (globeViewData.items || []).filter((flow) => selected.has(String(flow?.clientId || '').trim()));
  }, [globeViewData.items, selectedClientIds]);

  const visibleClientIdsInPanel = useMemo(() => {
    const query = String(clientPanelQuery || '').trim().toLowerCase();
    if (!query) {
      return globeClientIds;
    }
    return globeClientIds.filter((id) => `client ${id}`.toLowerCase().includes(query) || id.toLowerCase().includes(query));
  }, [clientPanelQuery, globeClientIds]);

  useEffect(() => {
    if (!pendingChanges) {
      return undefined;
    }

    const timeoutId = window.setTimeout(() => {
      setAppliedFilters(filters);
      setPage(1);
    }, 400);

    return () => window.clearTimeout(timeoutId);
  }, [filters, pendingChanges]);

  const loadTransactions = useCallback(async () => {
    setLoading(true);
    setError('');

    try {
      const data = await listTransactions({
        ...appliedFilters,
        accountId: accountIdFilter,
        viewer: user,
        sortBy,
        sortDirection,
        page,
        pageSize: DEFAULT_PAGE_SIZE,
      });

      setTransactions(data.items);
      setTotal(data.total);
      setLastUpdatedAt(new Date());
    } catch (loadError) {
      setError(loadError.message || 'Failed to load transactions.');
    } finally {
      setLoading(false);
    }
  }, [accountIdFilter, appliedFilters, page, sortBy, sortDirection, user]);

  const loadGlobalView = useCallback(async () => {
    setGlobeLoading(true);
    setGlobeError('');

    try {
      const data = await getTransactionGlobalView({
        ...appliedFilters,
        viewer: user,
        limit: 700,
      });
      setGlobeViewData(data);
      setLastUpdatedAt(new Date());
    } catch (loadError) {
      setGlobeError(loadError.message || 'Failed to load global transaction flow.');
    } finally {
      setGlobeLoading(false);
    }
  }, [appliedFilters, user]);

  useEffect(() => {
    if (activeView !== 'table') {
      return;
    }
    loadTransactions();
  }, [activeView, loadTransactions]);

  useEffect(() => {
    if (activeView !== 'global') {
      return;
    }
    loadGlobalView();
  }, [activeView, loadGlobalView]);

  const activeFilterChips = useMemo(() => {
    const chips = [];

    if (appliedFilters.clientId) {
      chips.push({ id: 'clientId', label: `Client ID: ${appliedFilters.clientId}` });
    }

    if (accountIdFilter) {
      chips.push({ id: 'accountId', label: `Account ID: ${accountIdFilter}` });
    }

    if (appliedFilters.type !== 'all') {
      chips.push({ id: 'type', label: `Type: ${formatTransactionType(appliedFilters.type)}` });
    }

    if (appliedFilters.status !== 'all') {
      chips.push({ id: 'status', label: `Status: ${formatTransactionStatus(appliedFilters.status)}` });
    }

    if (appliedFilters.riskLevel && appliedFilters.riskLevel !== 'all') {
      chips.push({
        id: 'riskLevel',
        label: `Risk: ${formatRiskLabel(
          appliedFilters.riskLevel === 'low'
            ? 33
            : appliedFilters.riskLevel === 'medium'
              ? 66
              : 99
        )}`,
      });
    }

    if (appliedFilters.dateFrom || appliedFilters.dateTo) {
      const from = appliedFilters.dateFrom ? formatDate(appliedFilters.dateFrom) : 'Any';
      const to = appliedFilters.dateTo ? formatDate(appliedFilters.dateTo) : 'Any';
      chips.push({ id: 'date', label: `Date: ${from} - ${to}` });
    }

    if (appliedFilters.minAmount) {
      chips.push({ id: 'minAmount', label: `Min: ${appliedFilters.minAmount}` });
    }

    if (appliedFilters.maxAmount) {
      chips.push({ id: 'maxAmount', label: `Max: ${appliedFilters.maxAmount}` });
    }

    return chips;
  }, [accountIdFilter, appliedFilters]);

  const lastUpdatedLabel = useMemo(() => {
    if (!lastUpdatedAt) {
      return '';
    }
    return `Last updated ${new Intl.DateTimeFormat('en-SG', { timeStyle: 'short' }).format(lastUpdatedAt)}`;
  }, [lastUpdatedAt]);

  const listSummaryLabel = useMemo(() => {
    if (activeView === 'global') {
      if (globeLoading) {
        return 'Loading global transaction flow...';
      }
      const mapped = globeViewData?.total || 0;
      return `${mapped} mapped transaction flow${mapped === 1 ? '' : 's'}`;
    }

    if (loading) {
      return 'Loading transactions...';
    }

    return `${total} transaction${total === 1 ? '' : 's'}`;
  }, [activeView, globeLoading, globeViewData?.total, loading, total]);

  const activeError = activeView === 'global' ? globeError : error;

  const resetFilters = useCallback(() => {
    setFilters(baseFilters);
    setAccountIdFilter('');
  }, []);

  const clearFilterChip = useCallback((id) => {
    setFilters((previous) => {
      if (id === 'date') {
        return { ...previous, dateFrom: '', dateTo: '' };
      }
      if (id === 'type') {
        return { ...previous, type: 'all' };
      }
      if (id === 'status') {
        return { ...previous, status: 'all' };
      }
      if (id === 'riskLevel') {
        return { ...previous, riskLevel: 'all' };
      }
      if (id === 'clientId') {
        return { ...previous, clientId: '' };
      }
      if (id === 'minAmount') {
        return { ...previous, minAmount: '' };
      }
      if (id === 'maxAmount') {
        return { ...previous, maxAmount: '' };
      }
      return previous;
    });
    if (id === 'accountId') {
      setAccountIdFilter('');
    }
  }, []);

  return (
    <div className="space-y-4 p-4">
      <section className="overflow-hidden">
        <header className="border-b border-crm-border px-4 py-4 sm:px-5">
          <h1 className="text-3xl font-semibold text-crm-text">Transactions</h1>
        </header>

        <div className="space-y-6 p-4 sm:p-5">
          <Alert tone="danger" message={activeError} />

          <div className="flex flex-wrap items-center justify-between gap-3">
            {activeView === 'table' ? (
              <Button variant="secondary" size="sm" onClick={() => setShowFilters((previous) => !previous)}>
                {showFilters ? 'Hide Filters' : `Show Filters${activeFilterChips.length ? ` (${activeFilterChips.length})` : ''}`}
              </Button>
            ) : (
              <div />
            )}

            <div className="inline-flex w-fit flex-wrap items-center gap-1 rounded-xl border border-crm-border bg-crm-surfaceAlt/80 p-1">
              {VIEW_TABS.map((view) => (
                <button
                  key={view.key}
                  type="button"
                  className={`rounded-lg px-3 py-1.5 text-sm font-semibold transition-colors ${
                    activeView === view.key
                      ? 'bg-crm-bg text-crm-text shadow-[inset_0_0_0_1px_rgba(148,163,184,0.2)]'
                      : 'text-crm-textMuted hover:text-crm-text'
                  }`}
                  onClick={() => setActiveView(view.key)}
                >
                  {view.label}
                </button>
              ))}
            </div>
          </div>

          {showFilters ? (
            <TransactionFilters
              filters={filters}
              onFilterChange={(field, value) => setFilters((prev) => ({ ...prev, [field]: value }))}
              onReset={resetFilters}
              pendingChanges={pendingChanges}
            />
          ) : null}

          <div className="flex flex-wrap items-center justify-between gap-2 text-sm text-crm-textMuted">
            <div className="flex items-center gap-2">
              {activeView === 'global' ? (
                <div className="group relative inline-flex">
                  <span
                    tabIndex={0}
                    aria-label="Global view information"
                    className="inline-flex h-5 w-5 cursor-help items-center justify-center rounded-md text-crm-textMuted outline-none ring-crm-primary/70 transition-colors hover:text-crm-primary focus-visible:text-crm-primary focus-visible:ring-2"
                  >
                    <span
                      aria-hidden="true"
                      className="inline-flex h-3.5 w-3.5 items-center justify-center rounded-full bg-slate-300 text-[10px] font-bold leading-none text-slate-950"
                    >
                      i
                    </span>
                  </span>
                  <span className="pointer-events-none absolute left-0 top-full z-20 mt-3 hidden w-80 max-w-[85vw] rounded-xl border border-crm-primary/35 bg-crm-bg/95 px-3.5 py-2.5 text-xs leading-relaxed text-crm-text shadow-[0_14px_32px_rgba(2,8,23,0.55)] backdrop-blur-sm group-hover:block group-focus-within:block">
                    <span className="absolute -top-1.5 left-3 h-3 w-3 rotate-45 border-l border-t border-crm-primary/35 bg-crm-bg/95" aria-hidden="true" />
                    {GLOBAL_VIEW_TOOLTIP_TEXT}
                  </span>
                </div>
              ) : null}
              <p>{listSummaryLabel}</p>
            </div>
            {lastUpdatedLabel ? <p>{lastUpdatedLabel}</p> : null}
          </div>

          {activeFilterChips.length > 0 ? (
            <div className="flex flex-wrap items-center gap-2">
              {activeFilterChips.map((chip) => (
                <button
                  key={chip.id}
                  type="button"
                  onClick={() => clearFilterChip(chip.id)}
                  className="inline-flex items-center gap-1 rounded-full border border-crm-primary/35 bg-crm-primary/10 px-2.5 py-1 text-xs font-medium text-crm-text transition-colors hover:border-crm-primary/60 hover:bg-crm-primary/20"
                >
                  <span>{chip.label}</span>
                  <span aria-hidden="true">x</span>
                </button>
              ))}
              <button
                type="button"
                onClick={resetFilters}
                className="text-xs font-medium text-crm-textMuted underline-offset-2 hover:text-crm-text hover:underline"
              >
                Clear all
              </button>
            </div>
          ) : null}

          {activeView === 'table' ? (
            <>
              <TransactionsTable
                transactions={transactions}
                loading={loading}
                sortBy={sortBy}
                sortDirection={sortDirection}
                onSortChange={(nextSortBy, nextSortDirection) => {
                  setSortBy(nextSortBy);
                  setSortDirection(nextSortDirection);
                  setPage(1);
                }}
              />
              <Pagination
                page={page}
                totalItems={total}
                pageSize={DEFAULT_PAGE_SIZE}
                onPageChange={setPage}
              />
            </>
          ) : (
            <div className="relative">
              <TransactionGlobeView
                flows={filteredGlobeFlows}
                summary={globeViewData.summary}
                bank={globeViewData.bank}
                terrain={globeViewData.terrain}
                loading={globeLoading}
                hasActiveFilters={activeFilterChips.length > 0}
                onClearFilters={activeFilterChips.length > 0 ? resetFilters : null}
              />

              <div className="pointer-events-none absolute left-4 top-4 z-30 w-[320px] max-w-[calc(100%-2rem)]">
                {showClientPanel ? (
                  <div className="pointer-events-auto rounded-panel border border-crm-border bg-crm-surfaceAlt/75 p-4 shadow-[0_18px_34px_rgba(2,8,23,0.34)] backdrop-blur-md">
                    <div className="flex items-start justify-between gap-3">
                      <div>
                        <p className="text-sm font-semibold text-crm-text">Clients</p>
                        <p className="mt-0.5 text-xs text-crm-textMuted">
                          Showing {selectedClientIds.length || globeClientIds.length}/{globeClientIds.length}
                        </p>
                      </div>
                      <button
                        type="button"
                        onClick={() => setShowClientPanel(false)}
                        className="inline-flex items-center gap-1 rounded-full border border-crm-border bg-crm-bg/70 px-2 py-1 text-xs font-medium text-crm-textMuted transition-colors hover:border-crm-primary/40 hover:text-crm-text"
                      >
                        Hide
                      </button>
                    </div>

                    <div className="mt-3 flex items-center gap-2">
                      <button
                        type="button"
                        onClick={() => setSelectedClientIds(globeClientIds)}
                        disabled={!globeClientIds.length}
                        className="rounded-full border border-crm-border bg-crm-bg/70 px-3 py-1 text-xs font-medium text-crm-text transition-colors hover:border-crm-primary/40 disabled:cursor-not-allowed disabled:opacity-60"
                      >
                        Select all
                      </button>
                      <button
                        type="button"
                        onClick={() => setSelectedClientIds([])}
                        disabled={!selectedClientIds.length}
                        className="rounded-full border border-crm-border bg-crm-bg/70 px-3 py-1 text-xs font-medium text-crm-text transition-colors hover:border-crm-primary/40 disabled:cursor-not-allowed disabled:opacity-60"
                      >
                        Clear
                      </button>
                    </div>

                    <div className="mt-3">
                      <input
                        value={clientPanelQuery}
                        onChange={(event) => setClientPanelQuery(event.target.value)}
                        placeholder="Search clients..."
                        className="w-full rounded-xl border border-crm-border bg-crm-bg/70 px-3 py-2 text-sm text-crm-text placeholder:text-crm-textMuted shadow-inner outline-none transition-colors focus:border-crm-primary/60"
                      />
                    </div>

                    <div className="mt-3 max-h-[340px] space-y-2 overflow-auto pr-1">
                      {visibleClientIdsInPanel.length ? (
                        visibleClientIdsInPanel.map((id) => {
                          const checked = selectedClientIds.length
                            ? selectedClientIds.includes(id)
                            : globeClientIds.includes(id);
                          return (
                            <label
                              key={id}
                              className="flex cursor-pointer items-center justify-between gap-3 rounded-xl border border-crm-border/70 bg-crm-bg/55 px-3 py-2 text-sm text-crm-text transition-colors hover:border-crm-primary/45"
                            >
                              <span className="font-medium">Client {id}</span>
                              <input
                                type="checkbox"
                                checked={checked}
                                onChange={() => {
                                  setSelectedClientIds((previous) => {
                                    const base = previous.length ? previous : globeClientIds;
                                    const has = base.includes(id);
                                    if (has) {
                                      return base.filter((value) => value !== id);
                                    }
                                    return [...base, id];
                                  });
                                }}
                                className="h-4 w-4 accent-cyan-400"
                              />
                            </label>
                          );
                        })
                      ) : (
                        <p className="rounded-xl border border-crm-border/70 bg-crm-bg/55 px-3 py-3 text-sm text-crm-textMuted">
                          No clients match your search.
                        </p>
                      )}
                    </div>
                  </div>
                ) : (
                  <button
                    type="button"
                    onClick={() => setShowClientPanel(true)}
                    className="pointer-events-auto inline-flex items-center gap-2 rounded-panel border border-crm-border bg-crm-surfaceAlt/75 px-4 py-3 text-sm font-semibold text-crm-text shadow-[0_18px_34px_rgba(2,8,23,0.34)] backdrop-blur-md transition-colors hover:border-crm-primary/40"
                  >
                    Show clients
                    <span className="text-xs font-medium text-crm-textMuted">
                      ({selectedClientIds.length || globeClientIds.length}/{globeClientIds.length})
                    </span>
                  </button>
                )}
              </div>
            </div>
          )}
        </div>
      </section>
    </div>
  );
}

export default TransactionsPage;
