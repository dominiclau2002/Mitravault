import { useCallback, useEffect, useMemo, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import PageShell from '../components/layout/PageShell';
import Alert from '../components/feedback/Alert';
import Pagination from '../components/common/Pagination';
import Button from '../components/common/Button';
import TransactionFilters from '../features/transactions/TransactionFilters';
import TransactionsTable from '../features/transactions/TransactionsTable';
import TransactionGlobeView from '../features/transactions/TransactionGlobeView';
import useAuth from '../hooks/useAuth';
import { DEFAULT_PAGE_SIZE } from '../utils/constants';
import { getTransactionGlobalView, listTransactions } from '../services/transactionService';
import { formatDate, formatTransactionType } from '../utils/formatters';

const baseFilters = {
  search: '',
  type: 'all',
  datePreset: 'any',
  dateFrom: '',
  dateTo: '',
  minAmount: '',
  maxAmount: '',
};

const PRESET_LABELS = {
  '7d': 'Last 7 days',
  '30d': 'Last 30 days',
  '90d': 'Last 90 days',
};

const VIEW_TABS = [
  { key: 'table', label: 'Table View' },
  { key: 'global', label: 'Global View' },
];

const filterKeys = Object.keys(baseFilters);

const hasFilterChanges = (left, right) =>
  filterKeys.some((key) => String(left[key] ?? '') !== String(right[key] ?? ''));

function TransactionsPage() {
  const { user } = useAuth();
  const [searchParams] = useSearchParams();

  const initialFilters = useMemo(
    () => ({
      ...baseFilters,
      search: searchParams.get('search') || searchParams.get('clientId') || searchParams.get('accountId') || '',
    }),
    [searchParams]
  );

  const [activeView, setActiveView] = useState('table');
  const [filters, setFilters] = useState(initialFilters);
  const [appliedFilters, setAppliedFilters] = useState(initialFilters);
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
  const [lastUpdatedAt, setLastUpdatedAt] = useState(null);
  const [showFilters, setShowFilters] = useState(Boolean(initialFilters.search));
  const pendingChanges = useMemo(
    () => hasFilterChanges(filters, appliedFilters),
    [filters, appliedFilters]
  );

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
        viewer: user,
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
  }, [appliedFilters, page, user]);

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

    if (appliedFilters.search) {
      chips.push({ id: 'search', label: `Search: ${appliedFilters.search}` });
    }

    if (appliedFilters.type !== 'all') {
      chips.push({ id: 'type', label: `Type: ${formatTransactionType(appliedFilters.type)}` });
    }

    if (appliedFilters.dateFrom || appliedFilters.dateTo) {
      if (PRESET_LABELS[appliedFilters.datePreset]) {
        chips.push({ id: 'date', label: PRESET_LABELS[appliedFilters.datePreset] });
      } else {
        const from = appliedFilters.dateFrom ? formatDate(appliedFilters.dateFrom) : 'Any';
        const to = appliedFilters.dateTo ? formatDate(appliedFilters.dateTo) : 'Any';
        chips.push({ id: 'date', label: `Date: ${from} - ${to}` });
      }
    }

    if (appliedFilters.minAmount) {
      chips.push({ id: 'minAmount', label: `Min: ${appliedFilters.minAmount}` });
    }

    if (appliedFilters.maxAmount) {
      chips.push({ id: 'maxAmount', label: `Max: ${appliedFilters.maxAmount}` });
    }

    return chips;
  }, [appliedFilters]);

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
  }, []);

  const clearFilterChip = useCallback((id) => {
    setFilters((previous) => {
      if (id === 'date') {
        return { ...previous, datePreset: 'any', dateFrom: '', dateTo: '' };
      }
      if (id === 'type') {
        return { ...previous, type: 'all' };
      }
      if (id === 'search') {
        return { ...previous, search: '' };
      }
      if (id === 'minAmount') {
        return { ...previous, minAmount: '' };
      }
      if (id === 'maxAmount') {
        return { ...previous, maxAmount: '' };
      }
      return previous;
    });
  }, []);

  return (
    <PageShell title="Transactions" subtitle="Filter and inspect account transaction activity.">
      <Alert tone="danger" message={activeError} />

      <div className="flex flex-wrap items-center justify-between gap-3">
        <Button variant="secondary" size="sm" onClick={() => setShowFilters((previous) => !previous)}>
          {showFilters ? 'Hide Filters' : `Show Filters${activeFilterChips.length ? ` (${activeFilterChips.length})` : ''}`}
        </Button>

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
        <p>{listSummaryLabel}</p>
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
          <TransactionsTable transactions={transactions} loading={loading} />
          <Pagination
            page={page}
            totalItems={total}
            pageSize={DEFAULT_PAGE_SIZE}
            onPageChange={setPage}
          />
        </>
      ) : (
        <TransactionGlobeView
          flows={globeViewData.items}
          summary={globeViewData.summary}
          bank={globeViewData.bank}
          terrain={globeViewData.terrain}
          loading={globeLoading}
        />
      )}
    </PageShell>
  );
}

export default TransactionsPage;
