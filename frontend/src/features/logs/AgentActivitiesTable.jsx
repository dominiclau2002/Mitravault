import Table from '../../components/common/Table';
import SkeletonRows from '../../components/feedback/SkeletonRows';
import { formatDate } from '../../utils/formatters';

const formatTime = (value) => {
  if (!value) {
    return '-';
  }

  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return '-';
  }

  return new Intl.DateTimeFormat('en-SG', {
    timeStyle: 'short',
  }).format(date);
};

function AgentActivitiesTable({ activities, loading }) {
  const columns = [
    {
      key: 'date',
      header: 'Date',
      render: (row) => formatDate(row.timestamp),
    },
    {
      key: 'time',
      header: 'Time',
      render: (row) => formatTime(row.timestamp),
    },
    { key: 'operation', header: 'Operation' },
    { key: 'entityType', header: 'Entity' },
    { key: 'summary', header: 'Summary' },
    { key: 'agentId', header: 'Agent ID' },
  ];

  if (loading) {
    return <SkeletonRows rows={6} columns={6} />;
  }

  return <Table columns={columns} rows={activities} emptyState="No recent activities." />;
}

export default AgentActivitiesTable;
