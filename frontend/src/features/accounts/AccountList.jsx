import Button from '../../components/common/Button';
import Table from '../../components/common/Table';
import Badge from '../../components/common/Badge';
import SkeletonRows from '../../components/feedback/SkeletonRows';
import { formatCurrency, formatDateTime } from '../../utils/formatters';

function AccountList({ accounts, loading, onOpenAccount, onDeleteAccount }) {
  const columns = [
    { key: 'id', header: 'Account ID' },
    { key: 'type', header: 'Type' },
    { key: 'currency', header: 'Currency' },
    {
      key: 'status',
      header: 'Status',
      render: (row) =>
        row.status === 'open' ? <Badge label="Open" variant="success" /> : <Badge label="Closed" variant="danger" />,
    },
    {
      key: 'balance',
      header: 'Balance',
      render: (row) => formatCurrency(row.balance, row.currency),
    },
    {
      key: 'openedAt',
      header: 'Opened',
      render: (row) => formatDateTime(row.openedAt),
    },
    {
      key: 'actions',
      header: 'Actions',
      render: (row) => (
        <div className="flex flex-wrap gap-2">
          <Button variant="ghost" size="sm" onClick={() => onOpenAccount(row.id)}>
            Details
          </Button>
          <Button variant="danger" size="sm" onClick={() => onDeleteAccount(row)}>
            Delete
          </Button>
        </div>
      ),
    },
  ];

  if (loading) {
    return <SkeletonRows rows={4} columns={7} />;
  }

  return <Table columns={columns} rows={accounts} emptyState="No accounts for this client." />;
}

export default AccountList;
