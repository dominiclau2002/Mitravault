import { useCallback, useEffect, useMemo, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import PageShell from '../components/layout/PageShell';
import Alert from '../components/feedback/Alert';
import Pagination from '../components/common/Pagination';
import Button from '../components/common/Button';
import TransactionFilters from '../features/transactions/TransactionFilters';
import TransactionsTable from '../features/transactions/TransactionsTable';
import useAuth from '../hooks/useAuth';
import { DEFAULT_PAGE_SIZE } from '../utils/constants';
import { listTransactions } from '../services/transactionService';
import { formatDate } from '../utils/formatters';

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

  const [filters, setFilters] = useState(initialFilters);
  const [appliedFilters, setAppliedFilters] = useState(initialFilters);
  const [transactions, setTransactions] = useState([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(1);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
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

  useEffect(() => {
    loadTransactions();
  }, [loadTransactions]);

  const activeFilterChips = useMemo(() => {
    const chips = [];

    if (appliedFilters.search) {
      chips.push({ id: 'search', label: `Search: ${appliedFilters.search}` });
    }

    if (appliedFilters.type !== 'all') {
      chips.push({ id: 'type', label: `Type: ${appliedFilters.type}` });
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
      <Alert tone="danger" message={error} />
      <div className="flex items-center justify-between">
        <Button variant="secondary" size="sm" onClick={() => setShowFilters((previous) => !previous)}>
          {showFilters ? 'Hide Filters' : `Show Filters${activeFilterChips.length ? ` (${activeFilterChips.length})` : ''}`}
        </Button>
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
        <p>{loading ? 'Loading transactions...' : `${total} transaction${total === 1 ? '' : 's'}`}</p>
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

      <TransactionsTable transactions={transactions} loading={loading} />

      <Pagination
        page={page}
        totalItems={total}
        pageSize={DEFAULT_PAGE_SIZE}
        onPageChange={setPage}
      />

    </PageShell>
  );
}

export default TransactionsPage;
