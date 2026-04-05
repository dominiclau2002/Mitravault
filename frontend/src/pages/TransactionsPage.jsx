import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import Alert from '../components/feedback/Alert';
import Pagination from '../components/common/Pagination';
import Button from '../components/common/Button';
import TransactionFilters from '../features/transactions/TransactionFilters';
import TransactionsTable from '../features/transactions/TransactionsTable';
import TransactionGlobeView from '../features/transactions/TransactionGlobeView';
import TransactionDetailsModal from '../features/transactions/TransactionDetailsModal';
import useAuth from '../hooks/useAuth';
import useToast from '../hooks/useToast';
import { ROLES } from '../config/roles';
import { DEFAULT_PAGE_SIZE } from '../utils/constants';
import {
  getTransactionById,
  getTransactionGlobalView,
  listPendingFraudReviews,
  listTransactions,
  resolveFraudReview,
} from '../services/transactionService';
import { formatDate, formatRiskLabel, formatTransactionStatus, formatTransactionType, getRiskLevel } from '../utils/formatters';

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

const RISK_RANK = { low: 0, medium: 1, high: 2 };
const GLOBE_RISK_PAGE_SIZE = 500;
const GLOBE_RISK_MAX_PAGES = 20;
const COUNTRY_COORDINATE_FALLBACK = {
  SG: { latitude: 1.3521, longitude: 103.8198 },
  MY: { latitude: 4.2105, longitude: 101.9758 },
  ID: { latitude: -0.7893, longitude: 113.9213 },
  TH: { latitude: 15.87, longitude: 100.9925 },
  VN: { latitude: 14.0583, longitude: 108.2772 },
  PH: { latitude: 12.8797, longitude: 121.774 },
  JP: { latitude: 36.2048, longitude: 138.2529 },
  KR: { latitude: 35.9078, longitude: 127.7669 },
  CN: { latitude: 35.8617, longitude: 104.1954 },
  IN: { latitude: 20.5937, longitude: 78.9629 },
  AU: { latitude: -25.2744, longitude: 133.7751 },
  NZ: { latitude: -40.9006, longitude: 174.886 },
  US: { latitude: 37.0902, longitude: -95.7129 },
  CA: { latitude: 56.1304, longitude: -106.3468 },
  GB: { latitude: 55.3781, longitude: -3.436 },
  DE: { latitude: 51.1657, longitude: 10.4515 },
  FR: { latitude: 46.2276, longitude: 2.2137 },
  AE: { latitude: 23.4241, longitude: 53.8478 },
  HK: { latitude: 22.3193, longitude: 114.1694 },
};

const getRiskLevelFromEntry = (entry) => {
  const numericRisk = Number(entry?.riskScore);
  if (Number.isFinite(numericRisk)) {
    return getRiskLevel(numericRisk);
  }

  const declared = String(entry?.riskLevel || '').trim().toLowerCase();
  if (declared === 'high' || declared === 'medium' || declared === 'low') {
    return declared;
  }

  const status = String(entry?.status || '').trim().toUpperCase();
  if (status === 'REJECTED') {
    return 'high';
  }
  if (status === 'PENDING_REVIEW') {
    return 'medium';
  }
  return 'low';
};

const FRAUD_RESOLVER_ROLES = new Set([ROLES.AGENT, ROLES.ADMIN, ROLES.ROOT]);

function TransactionsPage() {
  const { user } = useAuth();
  const { showSuccess } = useToast();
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
  const [globeTransactions, setGlobeTransactions] = useState([]);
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
    candidateClientIds: [],
  });
  const [showClientPanel, setShowClientPanel] = useState(true);
  const [overlayTab, setOverlayTab] = useState('fraud');
  const [focusedFraudArea, setFocusedFraudArea] = useState(null);
  const [clientPanelQuery, setClientPanelQuery] = useState('');
  const [selectedClientIds, setSelectedClientIds] = useState([]);
  /** When true, empty selection means “none”; when false, empty only happens before first sync (treat as all flows). */
  const allowEmptyClientSelectionRef = useRef(false);
  const [pendingFraud, setPendingFraud] = useState([]);
  const [lastUpdatedAt, setLastUpdatedAt] = useState(null);
  const [selectedTransaction, setSelectedTransaction] = useState(null);
  const [showTransactionDetails, setShowTransactionDetails] = useState(false);
  const [transactionDetailsVariant, setTransactionDetailsVariant] = useState('full');
  const [fraudResolveBusyAction, setFraudResolveBusyAction] = useState(null);
  const [showFilters, setShowFilters] = useState(Boolean(initialFilters.clientId || accountIdFromQuery));
  const pendingChanges = useMemo(
    () => hasFilterChanges(filters, appliedFilters),
    [filters, appliedFilters]
  );

  const globeClientIds = useMemo(() => {
    const ids = new Set();
    (globeViewData?.candidateClientIds || []).forEach((id) => {
      const value = String(id || '').trim();
      if (value) {
        ids.add(value);
      }
    });
    (globeViewData?.items || []).forEach((flow) => {
      const value = String(flow?.clientId || '').trim();
      if (value) {
        ids.add(value);
      }
    });
    return Array.from(ids).sort((a, b) => a.localeCompare(b, undefined, { numeric: true, sensitivity: 'base' }));
  }, [globeViewData?.candidateClientIds, globeViewData?.items]);

  useEffect(() => {
    if (activeView !== 'global') {
      return;
    }

    setSelectedClientIds((previous) => {
      if (!globeClientIds.length) {
        return [];
      }

      if (!previous.length && !allowEmptyClientSelectionRef.current) {
        return globeClientIds;
      }

      if (!previous.length && allowEmptyClientSelectionRef.current) {
        return [];
      }

      const filtered = previous.filter((id) => globeClientIds.includes(id));
      if (!filtered.length) {
        return allowEmptyClientSelectionRef.current ? [] : globeClientIds;
      }
      return filtered;
    });
  }, [activeView, globeClientIds]);

  const filteredGlobeFlows = useMemo(() => {
    if (!selectedClientIds.length) {
      if (allowEmptyClientSelectionRef.current) {
        return [];
      }
      return globeViewData.items || [];
    }
    const selected = new Set(selectedClientIds);
    return (globeViewData.items || []).filter((flow) => selected.has(String(flow?.clientId || '').trim()));
  }, [globeViewData.items, selectedClientIds]);

  const selectedClientSet = useMemo(() => new Set(selectedClientIds), [selectedClientIds]);

  const countryRiskLookup = useMemo(() => {
    const lookup = new Map();
    const seenIds = new Set();

    const includeByClient = (entry) => {
      if (!selectedClientSet.size) {
        return !allowEmptyClientSelectionRef.current;
      }
      const clientId = String(entry?.clientId || '').trim();
      return selectedClientSet.has(clientId);
    };

    const ingest = (entry) => {
      if (!includeByClient(entry)) {
        return;
      }

      const transactionId = String(entry?.transactionId || entry?.id || '').trim();
      if (transactionId) {
        if (seenIds.has(transactionId)) {
          return;
        }
        seenIds.add(transactionId);
      }

      const countryCode = String(entry?.countryCode || entry?.country || '').trim().toUpperCase();
      if (!countryCode) {
        return;
      }

      const numericRisk = Number(entry?.riskScore);
      const riskScore = Number.isFinite(numericRisk) ? numericRisk : null;
      const riskLevel = getRiskLevelFromEntry(entry);

      const previous = lookup.get(countryCode);
      if (!previous) {
        lookup.set(countryCode, { riskLevel, riskScore: riskScore ?? 0, count: 1 });
        return;
      }

      const previousRank = RISK_RANK[previous.riskLevel] ?? 0;
      const nextRank = RISK_RANK[riskLevel] ?? 0;
      if (nextRank > previousRank) {
        previous.riskLevel = riskLevel;
      }
      previous.riskScore = Math.max(previous.riskScore ?? 0, riskScore ?? 0);
      previous.count += 1;
    };

    (globeTransactions || []).forEach(ingest);
    (transactions || []).forEach(ingest);
    (pendingFraud || []).forEach(ingest);

    return lookup;
  }, [globeTransactions, pendingFraud, selectedClientSet, transactions]);

  const fraudAreas = useMemo(() => {
    const bankLat = Number(globeViewData?.bank?.latitude);
    const bankLon = Number(globeViewData?.bank?.longitude);
    const bankLatitude = Number.isFinite(bankLat) ? bankLat : 1.3521;
    const bankLongitude = Number.isFinite(bankLon) ? bankLon : 103.8198;
    const coordinatesByCountry = new Map();
    (filteredGlobeFlows || []).forEach((flow) => {
      const countryCode = String(flow?.countryCode || flow?.country || '').trim().toUpperCase();
      if (!countryCode || coordinatesByCountry.has(countryCode)) {
        return;
      }

      const fromLat = Number(flow?.fromLatitude);
      const fromLon = Number(flow?.fromLongitude);
      const toLat = Number(flow?.toLatitude);
      const toLon = Number(flow?.toLongitude);
      const fromDiffers =
        Number.isFinite(fromLat)
        && Number.isFinite(fromLon)
        && (Math.abs(fromLat - bankLatitude) > 0.0001 || Math.abs(fromLon - bankLongitude) > 0.0001);
      const toDiffers =
        Number.isFinite(toLat)
        && Number.isFinite(toLon)
        && (Math.abs(toLat - bankLatitude) > 0.0001 || Math.abs(toLon - bankLongitude) > 0.0001);
      coordinatesByCountry.set(countryCode, {
        latitude: fromDiffers ? fromLat : toDiffers ? toLat : toLat || fromLat || bankLatitude,
        longitude: fromDiffers ? fromLon : toDiffers ? toLon : toLon || fromLon || bankLongitude,
      });
    });

    return Array.from(countryRiskLookup.entries())
      .map(([countryCode, riskEntry]) => {
        const fallbackCoordinate = COUNTRY_COORDINATE_FALLBACK[countryCode];
        const coordinate = coordinatesByCountry.get(countryCode) || fallbackCoordinate;
        if (!coordinate) {
          return null;
        }
        return {
          countryCode,
          latitude: coordinate.latitude,
          longitude: coordinate.longitude,
          riskLevel: riskEntry?.riskLevel || 'low',
          maxRiskScore: Number(riskEntry?.riskScore) || 0,
          count: Number(riskEntry?.count) || 0,
        };
      })
      .filter(Boolean)
      .sort((a, b) => {
        const delta = (RISK_RANK[b.riskLevel] ?? 0) - (RISK_RANK[a.riskLevel] ?? 0);
        if (delta !== 0) return delta;
        return (b.count || 0) - (a.count || 0);
      });
  }, [countryRiskLookup, filteredGlobeFlows, globeViewData?.bank?.latitude, globeViewData?.bank?.longitude]);

  useEffect(() => {
    if (!import.meta.env.DEV || !fraudAreas.length) {
      return;
    }
    const riskByCountry = Object.fromEntries(
      fraudAreas.map((area) => [area.countryCode, { riskLevel: area.riskLevel, count: area.count }])
    );
    const missingRisk = (filteredGlobeFlows || []).filter((flow) => flow?.riskScore === null || flow?.riskScore === undefined);
    const caRiskFromLookup = countryRiskLookup.get('CA') || null;
    const caFlowSample = (filteredGlobeFlows || [])
      .filter((flow) => String(flow?.countryCode || flow?.country || '').trim().toUpperCase() === 'CA')
      .slice(0, 3)
      .map((flow) => ({
        transactionId: flow?.transactionId || flow?.id,
        riskScore: flow?.riskScore,
        status: flow?.status,
      }));
    // Dev-only instrumentation to validate fraud area inputs stay aligned with table/globe data
    // eslint-disable-next-line no-console
    console.debug('[FraudAreas][debug]', {
      riskByCountry,
      sourceFlows: filteredGlobeFlows?.length || 0,
      globeTransactions: globeTransactions.length,
      flowsMissingRisk: missingRisk.length,
      caRiskFromLookup,
      caFlowSample,
      sampleMissing: missingRisk.slice(0, 3).map((flow) => ({
        transactionId: flow?.transactionId || flow?.id,
        country: flow?.countryCode || flow?.country,
        status: flow?.status,
      })),
      pendingFraudCount: pendingFraud.length,
    });
  }, [countryRiskLookup, fraudAreas, filteredGlobeFlows, globeTransactions, pendingFraud]);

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

  const loadRiskSourceTransactions = useCallback(async () => {
    const aggregated = [];
    let expectedTotal = Number.POSITIVE_INFINITY;
    let currentPage = 1;

    while (currentPage <= GLOBE_RISK_MAX_PAGES && aggregated.length < expectedTotal) {
      // Build a complete country-risk source (not just table pagination)
      const response = await listTransactions({
        ...appliedFilters,
        accountId: accountIdFilter,
        viewer: user,
        sortBy: 'date',
        sortDirection: 'desc',
        page: currentPage,
        pageSize: GLOBE_RISK_PAGE_SIZE,
      });

      const pageItems = Array.isArray(response?.items) ? response.items : [];
      aggregated.push(...pageItems);

      const total = Number(response?.total);
      expectedTotal = Number.isFinite(total) && total >= 0 ? total : aggregated.length;
      if (!pageItems.length) {
        break;
      }
      currentPage += 1;
    }

    return aggregated;
  }, [accountIdFilter, appliedFilters, user]);

  const loadGlobalView = useCallback(async () => {
    setGlobeLoading(true);
    setGlobeError('');

    try {
      const [data, pending, riskSourceTx] = await Promise.all([
        getTransactionGlobalView({
          ...appliedFilters,
          viewer: user,
          limit: 700,
        }),
        listPendingFraudReviews().catch(() => []),
        loadRiskSourceTransactions().catch(() => []),
      ]);

      const baseRiskTransactions = Array.isArray(riskSourceTx) ? riskSourceTx : [];
      const knownTransactionIds = new Set(
        baseRiskTransactions
          .map((entry) => String(entry?.transactionId || entry?.id || '').trim())
          .filter(Boolean)
      );
      const missingFlowIds = Array.from(
        new Set(
          (data?.items || [])
            .map((flow) => String(flow?.transactionId || flow?.id || '').trim())
            .filter((id) => id && !knownTransactionIds.has(id))
        )
      );

      let fallbackTransactions = [];
      if (missingFlowIds.length) {
        const detailResults = await Promise.allSettled(
          missingFlowIds.slice(0, 300).map((transactionId) => getTransactionById(transactionId, user))
        );
        fallbackTransactions = detailResults
          .filter((result) => result.status === 'fulfilled')
          .map((result) => result.value);
      }

      setGlobeViewData(data);
      setPendingFraud(pending);
      setGlobeTransactions([...baseRiskTransactions, ...fallbackTransactions]);
      setLastUpdatedAt(new Date());
    } catch (loadError) {
      setGlobeError(loadError.message || 'Failed to load global transaction flow.');
    } finally {
      setGlobeLoading(false);
    }
  }, [appliedFilters, loadRiskSourceTransactions, user]);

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
      // Global view: no numeric summary beside the info icon — details belong in the tooltip.
      return '';
    }

    if (loading) {
      return 'Loading transactions...';
    }

    return `${total} transaction${total === 1 ? '' : 's'}`;
  }, [activeView, globeLoading, loading, total]);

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

  const canResolveFraud = FRAUD_RESOLVER_ROLES.has(user?.role);

  const mergeResolvedIntoFlow = useCallback((flow, updated) => {
    if (!flow || !updated) {
      return flow;
    }
    const tid = String(updated.transactionId || updated.id || '').trim();
    const fid = String(flow.transactionId || flow.id || '').trim();
    if (!tid || fid !== tid) {
      return flow;
    }
    return {
      ...flow,
      status: updated.status ?? flow.status,
      riskScore: updated.riskScore ?? flow.riskScore,
      triggeredSignals: updated.triggeredSignals ?? flow.triggeredSignals,
    };
  }, []);

  const handleFraudResolve = useCallback(
    async (action) => {
      const id = selectedTransaction?.id || selectedTransaction?.transactionId;
      if (!id) {
        return;
      }

      setFraudResolveBusyAction(action);
      try {
        const updated = await resolveFraudReview(id, action);
        const resolvedId = String(updated.transactionId || updated.id || '').trim();

        setPendingFraud((previous) =>
          (previous || []).filter(
            (entry) => String(entry?.transactionId || entry?.id || '').trim() !== resolvedId
          )
        );

        setTransactions((previous) =>
          previous.map((entry) =>
            String(entry?.id || entry?.transactionId || '').trim() === resolvedId ? { ...entry, ...updated } : entry
          )
        );

        setGlobeTransactions((previous) =>
          previous.map((entry) =>
            String(entry?.id || entry?.transactionId || '').trim() === resolvedId ? { ...entry, ...updated } : entry
          )
        );

        setGlobeViewData((previous) => ({
          ...previous,
          items: (previous.items || []).map((flow) => mergeResolvedIntoFlow(flow, updated)),
        }));

        const successByAction = {
          APPROVE: 'Transaction approved. Fraud flag cleared.',
          BLOCK: 'Transaction blocked.',
          EMAIL_NOTIFY: 'Client notified. Transaction returned to pending for normal processing.',
        };
        showSuccess(successByAction[action] || 'Fraud review updated.');
        setShowTransactionDetails(false);
        setSelectedTransaction(null);
      } catch (resolveError) {
        const msg = resolveError.message || 'Failed to complete fraud review.';
        setError(msg);
        setGlobeError(msg);
      } finally {
        setFraudResolveBusyAction(null);
      }
    },
    [mergeResolvedIntoFlow, selectedTransaction, showSuccess]
  );

  const handleFraudAreaFocus = useCallback((area) => {
    const latitude = Number(area?.latitude);
    const longitude = Number(area?.longitude);
    if (!Number.isFinite(latitude) || !Number.isFinite(longitude)) {
      return;
    }

    setFocusedFraudArea({
      countryCode: String(area?.countryCode || '').trim().toUpperCase(),
      latitude,
      longitude,
      requestedAt: Date.now(),
    });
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
                <div className="inline-flex items-center gap-2">
                  <div className="group relative z-50 inline-flex shrink-0">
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
                    <span className="pointer-events-none absolute left-0 top-full z-[60] mt-3 hidden w-80 max-w-[85vw] rounded-xl border border-crm-primary/35 bg-crm-bg/95 px-3.5 py-2.5 text-xs leading-relaxed text-crm-text shadow-[0_14px_32px_rgba(2,8,23,0.55)] backdrop-blur-sm group-hover:block group-focus-within:block">
                      <span className="absolute -top-1.5 left-3 h-3 w-3 rotate-45 border-l border-t border-crm-primary/35 bg-crm-bg/95" aria-hidden="true" />
                      {GLOBAL_VIEW_TOOLTIP_TEXT}
                    </span>
                  </div>
                  <span className="font-medium text-crm-text">View transaction flows</span>
                </div>
              ) : null}
              {listSummaryLabel ? <p>{listSummaryLabel}</p> : null}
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
                onOpenDetails={async (row) => {
                  setSelectedTransaction(row);
                  setTransactionDetailsVariant('fraud');
                  setShowTransactionDetails(true);
                  try {
                    const refreshed = await getTransactionById(row?.id || row?.transactionId, user);
                    setSelectedTransaction(refreshed || row);
                  } catch {
                    // fall back to row data; keep modal usable
                  }
                }}
              />
              <Pagination
                page={page}
                totalItems={total}
                pageSize={DEFAULT_PAGE_SIZE}
                onPageChange={setPage}
              />

              <TransactionDetailsModal
                transaction={selectedTransaction}
                isOpen={showTransactionDetails}
                onClose={() => setShowTransactionDetails(false)}
                variant={transactionDetailsVariant}
                fraudActionsEnabled={canResolveFraud && transactionDetailsVariant === 'fraud'}
                onFraudResolve={handleFraudResolve}
                fraudResolveBusyAction={fraudResolveBusyAction}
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
                fraudAreas={overlayTab === 'fraud' ? fraudAreas : []}
                focusArea={focusedFraudArea}
                hasActiveFilters={activeFilterChips.length > 0}
                onClearFilters={activeFilterChips.length > 0 ? resetFilters : null}
              />

              <div className="pointer-events-none absolute left-4 top-4 z-30 w-[320px] max-w-[calc(100%-2rem)]">
                {showClientPanel ? (
                  <div className="pointer-events-auto flex max-h-[min(460px,calc(100vh-9rem))] flex-col overflow-hidden rounded-panel border border-crm-border bg-crm-surfaceAlt/75 p-4 shadow-[0_18px_34px_rgba(2,8,23,0.34)] backdrop-blur-md">
                    <div className="mb-3 flex shrink-0 items-center justify-between gap-3">
                      <div className="text-xs font-semibold tracking-[0.16em] text-crm-textMuted">DATA SOURCES</div>
                      <button
                        type="button"
                        onClick={() => setShowClientPanel(false)}
                        className="inline-flex items-center gap-1 rounded-full border border-crm-border bg-crm-bg/70 px-2 py-1 text-xs font-medium text-crm-textMuted transition-colors hover:border-crm-primary/40 hover:text-crm-text"
                      >
                        Hide
                      </button>
                    </div>

                    <div className="flex shrink-0 items-center gap-2 rounded-full border border-crm-border bg-crm-bg/55 p-1">
                      <button
                        type="button"
                        onClick={() => setOverlayTab('fraud')}
                        className={`flex-1 rounded-full px-3 py-1.5 text-sm font-semibold transition-colors ${
                          overlayTab === 'fraud'
                            ? 'bg-crm-bg text-crm-text shadow-[inset_0_0_0_1px_rgba(148,163,184,0.22)]'
                            : 'text-crm-textMuted hover:text-crm-text'
                        }`}
                      >
                        Fraud Areas
                      </button>
                      <button
                        type="button"
                        onClick={() => setOverlayTab('clients')}
                        className={`flex-1 rounded-full px-3 py-1.5 text-sm font-semibold transition-colors ${
                          overlayTab === 'clients'
                            ? 'bg-crm-bg text-crm-text shadow-[inset_0_0_0_1px_rgba(148,163,184,0.22)]'
                            : 'text-crm-textMuted hover:text-crm-text'
                        }`}
                      >
                        Clients
                      </button>
                    </div>

                    <div className="mt-4 flex min-h-0 flex-1 flex-col overflow-hidden">
                    {overlayTab === 'fraud' ? (
                      <>
                        <div className="flex shrink-0 items-start justify-between gap-3">
                          <div>
                            <p className="text-sm font-semibold text-crm-text">Fraud Areas</p>
                            <p className="mt-0.5 text-xs text-crm-textMuted">
                              {fraudAreas.length ? `${fraudAreas.length} country hotspot${fraudAreas.length === 1 ? '' : 's'}` : 'No mapped areas yet'}
                            </p>
                          </div>
                        </div>

                        <div className="mt-3 min-h-0 flex-1 space-y-2 overflow-y-auto overflow-x-hidden overscroll-y-contain pr-1 [scrollbar-gutter:stable]">
                          {fraudAreas.length ? (
                            fraudAreas.map((area) => {
                              const isFocused = focusedFraudArea?.countryCode === area.countryCode;
                              const label = area.riskLevel === 'high' ? 'High' : area.riskLevel === 'medium' ? 'Medium' : 'Low';
                              const badge =
                                area.riskLevel === 'high'
                                  ? 'border-red-400/50 bg-red-500/15 text-crm-text'
                                  : area.riskLevel === 'medium'
                                    ? 'border-amber-400/50 bg-amber-500/15 text-crm-text'
                                    : 'border-emerald-400/50 bg-emerald-500/15 text-crm-text';
                              return (
                                <button
                                  type="button"
                                  key={area.countryCode}
                                  onClick={() => handleFraudAreaFocus(area)}
                                  className={`flex w-full items-center justify-between gap-3 rounded-xl border px-3 py-2 text-left text-sm text-crm-text transition-colors ${
                                    isFocused
                                      ? 'border-crm-primary/55 bg-crm-primary/15'
                                      : 'border-crm-border/70 bg-crm-bg/55 hover:border-crm-primary/45'
                                  }`}
                                >
                                  <div className="min-w-0">
                                    <p className="truncate font-semibold">{area.countryCode}</p>
                                    <p className="mt-0.5 text-xs text-crm-textMuted">{area.count} transaction(s) mapped</p>
                                  </div>
                                  <div className={`shrink-0 rounded-full border px-2.5 py-1 text-xs font-semibold ${badge}`}>
                                    {label}
                                  </div>
                                </button>
                              );
                            })
                          ) : (
                            <p className="rounded-xl border border-crm-border/70 bg-crm-bg/55 px-3 py-3 text-sm text-crm-textMuted">
                              Fraud areas will appear once transactions have risk scores and mapped countries.
                            </p>
                          )}
                        </div>
                      </>
                    ) : (
                      <>
                        <div className="flex shrink-0 items-start justify-between gap-3">
                          <div>
                            <p className="text-sm font-semibold text-crm-text">Clients</p>
                            <p className="mt-0.5 text-xs text-crm-textMuted">
                              Showing {selectedClientIds.length}/{globeClientIds.length}
                            </p>
                          </div>
                        </div>

                        <div className="mt-3 flex shrink-0 items-center gap-2">
                          <button
                            type="button"
                            onClick={() => {
                              allowEmptyClientSelectionRef.current = false;
                              setSelectedClientIds([...globeClientIds]);
                            }}
                            disabled={!globeClientIds.length}
                            className="rounded-full border border-crm-border bg-crm-bg/70 px-3 py-1 text-xs font-medium text-crm-text transition-colors hover:border-crm-primary/40 disabled:cursor-not-allowed disabled:opacity-60"
                          >
                            Select all
                          </button>
                          <button
                            type="button"
                            onClick={() => {
                              allowEmptyClientSelectionRef.current = true;
                              setSelectedClientIds([]);
                            }}
                            disabled={!selectedClientIds.length}
                            className="rounded-full border border-crm-border bg-crm-bg/70 px-3 py-1 text-xs font-medium text-crm-text transition-colors hover:border-crm-primary/40 disabled:cursor-not-allowed disabled:opacity-60"
                          >
                            Clear
                          </button>
                        </div>

                        <div className="mt-3 shrink-0">
                          <input
                            value={clientPanelQuery}
                            onChange={(event) => setClientPanelQuery(event.target.value)}
                            placeholder="Search clients..."
                            className="w-full rounded-xl border border-crm-border bg-crm-bg/70 px-3 py-2 text-sm text-crm-text placeholder:text-crm-textMuted shadow-inner outline-none transition-colors focus:border-crm-primary/60"
                          />
                        </div>

                        <div className="mt-3 min-h-0 flex-1 space-y-2 overflow-y-auto overflow-x-hidden overscroll-y-contain pr-1 [scrollbar-gutter:stable]">
                          {visibleClientIdsInPanel.length ? (
                            visibleClientIdsInPanel.map((id) => {
                              const checked = selectedClientIds.includes(id);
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
                                        allowEmptyClientSelectionRef.current = false;
                                        const has = previous.includes(id);
                                        const next = has
                                          ? previous.filter((value) => value !== id)
                                          : [...previous, id];
                                        if (next.length === 0) {
                                          allowEmptyClientSelectionRef.current = true;
                                        }
                                        return next;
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
                      </>
                    )}
                    </div>
                  </div>
                ) : (
                  <button
                    type="button"
                    onClick={() => setShowClientPanel(true)}
                    className="pointer-events-auto inline-flex items-center gap-2 rounded-panel border border-crm-border bg-crm-surfaceAlt/75 px-4 py-3 text-sm font-semibold text-crm-text shadow-[0_18px_34px_rgba(2,8,23,0.34)] backdrop-blur-md transition-colors hover:border-crm-primary/40"
                  >
                    Show panel
                    <span className="text-xs font-medium text-crm-textMuted">
                      ({selectedClientIds.length}/{globeClientIds.length})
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
