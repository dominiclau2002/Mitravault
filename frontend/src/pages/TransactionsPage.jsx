import { useCallback, useEffect, useMemo, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import PageShell from '../components/layout/PageShell';
import Alert from '../components/feedback/Alert';
import Pagination from '../components/common/Pagination';
import TransactionFilters from '../features/transactions/TransactionFilters';
import TransactionsTable from '../features/transactions/TransactionsTable';
import TransactionDetailsModal from '../features/transactions/TransactionDetailsModal';
import useAuth from '../hooks/useAuth';
import { DEFAULT_PAGE_SIZE } from '../utils/constants';
import { getTransactionById, listTransactions } from '../services/transactionService';

const baseFilters = {
  accountId: '',
  type: 'all',
  dateFrom: '',
  dateTo: '',
  minAmount: '',
  maxAmount: '',
};

function TransactionsPage() {
  const { user } = useAuth();
  const [searchParams] = useSearchParams();

  const initialFilters = useMemo(
    () => ({
      ...baseFilters,
      accountId: searchParams.get('accountId') || '',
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
  const [selectedTransaction, setSelectedTransaction] = useState(null);
  const [detailsOpen, setDetailsOpen] = useState(false);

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
    } catch (loadError) {
      setError(loadError.message || 'Failed to load transactions.');
    } finally {
      setLoading(false);
    }
  }, [appliedFilters, page, user]);

  useEffect(() => {
    loadTransactions();
  }, [loadTransactions]);

  const openTransactionDetails = async (transactionId) => {
    setError('');

    try {
      const details = await getTransactionById(transactionId, user);
      setSelectedTransaction(details);
      setDetailsOpen(true);
    } catch (detailsError) {
      setError(detailsError.message || 'Failed to open transaction details.');
    }
  };

  return (
    <PageShell title="Transactions" subtitle="Filter and inspect account transaction activity.">
      <Alert tone="danger" message={error} />

      <TransactionFilters
        filters={filters}
        onFilterChange={(field, value) => setFilters((prev) => ({ ...prev, [field]: value }))}
        onApply={() => {
          setAppliedFilters(filters);
          setPage(1);
        }}
        onReset={() => {
          setFilters(baseFilters);
          setAppliedFilters(baseFilters);
          setPage(1);
        }}
      />

      <TransactionsTable
        transactions={transactions}
        loading={loading}
        onOpenDetails={openTransactionDetails}
      />

      <Pagination
        page={page}
        totalItems={total}
        pageSize={DEFAULT_PAGE_SIZE}
        onPageChange={setPage}
      />

      <TransactionDetailsModal
        isOpen={detailsOpen}
        transaction={selectedTransaction}
        onClose={() => {
          setDetailsOpen(false);
          setSelectedTransaction(null);
        }}
      />
    </PageShell>
  );
}

export default TransactionsPage;
