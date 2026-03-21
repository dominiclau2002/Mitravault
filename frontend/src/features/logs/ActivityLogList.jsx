import Table from '../../components/common/Table';
import { formatDateTime } from '../../utils/formatters';

function ActivityLogList({ logs }) {
  const columns = [
    {
      key: 'timestamp',
      header: 'Time',
      render: (row) => formatDateTime(row.timestamp),
    },
    { key: 'action', header: 'Action' },
    { key: 'message', header: 'Description' },
    { key: 'actorId', header: 'Actor ID' },
  ];

  return <Table columns={columns} rows={logs} emptyState="No activity logs for this client." />;
}

export default ActivityLogList;
