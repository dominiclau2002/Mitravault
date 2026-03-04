import Button from '../../components/common/Button';
import Table from '../../components/common/Table';
import Badge from '../../components/common/Badge';
import SkeletonRows from '../../components/feedback/SkeletonRows';
import { formatCurrency, formatDateTime } from '../../utils/formatters';

function TransactionsTable({ transactions, loading, onOpenDetails }) {
  const columns = [
    { key: 'id', header: 'Transaction ID' },
    { key: 'accountId', header: 'Account' },
    {
      key: 'timestamp',
      header: 'Timestamp',
      render: (row) => formatDateTime(row.timestamp),
    },
    {
      key: 'type',
      header: 'Type',
      render: (row) => <Badge label={row.type} variant={row.type === 'DEBIT' ? 'warning' : 'info'} />,
    },
    {
      key: 'amount',
      header: 'Amount',
      render: (row) => formatCurrency(row.amount, row.currency),
    },
    {
      key: 'status',
      header: 'Status',
      render: (row) =>
        row.status === 'POSTED' ? (
          <Badge label="Posted" variant="success" />
        ) : row.status === 'PENDING' ? (
          <Badge label="Pending" variant="warning" />
        ) : (
          <Badge label="Reversed" variant="danger" />
        ),
    },
    {
      key: 'actions',
      header: 'Actions',
      render: (row) => (
        <Button variant="ghost" size="sm" onClick={() => onOpenDetails(row.id)}>
          Details
        </Button>
      ),
    },
  ];

  if (loading) {
    return <SkeletonRows rows={8} columns={7} />;
  }

  return <Table columns={columns} rows={transactions} emptyState="No transactions match the current filters." />;
}

export default TransactionsTable;
