import Table from '../../components/common/Table';
import Badge from '../../components/common/Badge';
import SkeletonRows from '../../components/feedback/SkeletonRows';
import { formatCurrency, formatDate } from '../../utils/formatters';

const getStatusVariant = (status) => {
  const normalized = String(status || '').toUpperCase();
  if (normalized === 'COMPLETED' || normalized === 'APPROVED' || normalized === 'POSTED') {
    return 'success';
  }
  if (normalized === 'PENDING' || normalized === 'PENDING_REVIEW') {
    return 'warning';
  }
  if (normalized === 'FAILED' || normalized === 'REJECTED' || normalized === 'REVERSED') {
    return 'danger';
  }
  return 'info';
};

const getStatusLabel = (status) => {
  const normalized = String(status || '').toUpperCase();
  if (normalized === 'POSTED') {
    return 'COMPLETED';
  }
  return normalized || '-';
};

function TransactionsTable({ transactions, loading }) {
  const columns = [
    { key: 'transactionId', header: 'Transaction ID', render: (row) => row.transactionId || row.id || '-' },
    { key: 'clientId', header: 'Client ID', render: (row) => row.clientId || '-' },
    { key: 'accountId', header: 'Account ID', render: (row) => row.accountId || '-' },
    {
      key: 'type',
      header: 'Type',
      render: (row) => <Badge label={row.type || '-'} variant={row.type === 'D' ? 'warning' : 'info'} />,
    },
    {
      key: 'amount',
      header: 'Amount',
      render: (row) => formatCurrency(row.amount, row.currency),
    },
    {
      key: 'date',
      header: 'Date',
      render: (row) => formatDate(row.date || row.timestamp),
    },
    {
      key: 'status',
      header: 'Status',
      render: (row) => <Badge label={getStatusLabel(row.status)} variant={getStatusVariant(row.status)} />,
    },
  ];

  if (loading) {
    return <SkeletonRows rows={8} columns={7} />;
  }

  return <Table columns={columns} rows={transactions} emptyState="No transactions match the current filters." />;
}

export default TransactionsTable;
