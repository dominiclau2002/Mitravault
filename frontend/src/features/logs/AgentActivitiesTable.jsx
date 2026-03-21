import Table from '../../components/common/Table';
import SkeletonRows from '../../components/feedback/SkeletonRows';
import { formatDateTime } from '../../utils/formatters';

function AgentActivitiesTable({ activities, loading }) {
  const columns = [
    {
      key: 'timestamp',
      header: 'Time',
      render: (row) => formatDateTime(row.timestamp),
    },
    { key: 'operation', header: 'Operation' },
    { key: 'entityType', header: 'Entity' },
    { key: 'summary', header: 'Summary' },
    { key: 'agentId', header: 'Agent ID' },
  ];

  if (loading) {
    return <SkeletonRows rows={6} columns={5} />;
  }

  return <Table columns={columns} rows={activities} emptyState="No recent activities." />;
}

export default AgentActivitiesTable;
