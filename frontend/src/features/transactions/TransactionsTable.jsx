import Table from '../../components/common/Table';
import SkeletonRows from '../../components/feedback/SkeletonRows';
import { formatCurrency, formatDate, formatTransactionStatus, formatTransactionType } from '../../utils/formatters';

function SortIcon({ active, direction }) {
  const upStrokeClass = active && direction === 'asc' ? 'stroke-crm-primary' : 'stroke-crm-textMuted/70';
  const downStrokeClass = active && direction === 'desc' ? 'stroke-crm-primary' : 'stroke-crm-textMuted/70';

  return (
    <svg
      aria-hidden="true"
      viewBox="0 0 12 12"
      className="h-3.5 w-3.5 fill-none"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
    >
      <path d="M3 4.5L6 1.5L9 4.5" className={upStrokeClass} strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" />
      <path d="M3 7.5L6 10.5L9 7.5" className={downStrokeClass} strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" />
    </svg>
  );
}

function TransactionsTable({ transactions, loading, sortBy, sortDirection, onSortChange }) {
  const buildSortableHeader = (label, field) => (
    <button
      type="button"
      className="inline-flex items-center gap-2 text-left transition-colors hover:text-crm-primary"
      onClick={() => {
        if (sortBy === field) {
          onSortChange(field, sortDirection === 'asc' ? 'desc' : 'asc');
          return;
        }
        onSortChange(field, 'asc');
      }}
    >
      <span>{label}</span>
      <SortIcon active={sortBy === field} direction={sortDirection} />
    </button>
  );

  const columns = [
    { key: 'transactionId', header: 'Transaction ID', render: (row) => row.transactionId || row.id || '-' },
    { key: 'clientId', header: buildSortableHeader('Client ID', 'clientId'), render: (row) => row.clientId || '-' },
    { key: 'accountId', header: 'Account ID', render: (row) => row.accountId || '-' },
    {
      key: 'type',
      header: buildSortableHeader('Type', 'type'),
      render: (row) => formatTransactionType(row.type),
    },
    {
      key: 'amount',
      header: buildSortableHeader('Amount', 'amount'),
      render: (row) => formatCurrency(row.amount, row.currency),
    },
    {
      key: 'date',
      header: buildSortableHeader('Date', 'date'),
      render: (row) => formatDate(row.date || row.timestamp),
    },
    {
      key: 'status',
      header: buildSortableHeader('Status', 'status'),
      render: (row) => formatTransactionStatus(row.status),
    },
  ];

  if (loading) {
    return <SkeletonRows rows={8} columns={7} />;
  }

  return <Table columns={columns} rows={transactions} emptyState="No transactions match the current filters." />;
}

export default TransactionsTable;
