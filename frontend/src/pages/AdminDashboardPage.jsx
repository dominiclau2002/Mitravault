import { useCallback, useEffect, useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import Alert from '../components/feedback/Alert';
import Badge from '../components/common/Badge';
import Button from '../components/common/Button';
import Input from '../components/common/Input';
import Table from '../components/common/Table';
import SkeletonRows from '../components/feedback/SkeletonRows';
import CreateUserModal from '../features/users/CreateUserModal';
import useToast from '../hooks/useToast';
import { formatDateTime } from '../utils/formatters';
import { createUser, getRecentUserActivities, getUserSummary } from '../services/userService';

const mapActivityToRow = (activity) => ({
  ...activity,
  operation: activity.id?.includes('created') ? 'CREATE' : 'UPDATE',
  entityType: 'USER',
  summary: activity.message || 'N/A',
  agentId: '-',
});

const operationBadgeVariant = (operation) => {
  if (operation === 'CREATE') {
    return 'success';
  }

  return 'neutral';
};

function AdminDashboardPage() {
  const navigate = useNavigate();
  const { showSuccess } = useToast();

  const [summary, setSummary] = useState({ totalUsers: 0 });
  const [activities, setActivities] = useState([]);
  const [activitiesLoading, setActivitiesLoading] = useState(true);
  const [actionLoading, setActionLoading] = useState(false);
  const [error, setError] = useState('');
  const [createOpen, setCreateOpen] = useState(false);
  const [activitySearchInput, setActivitySearchInput] = useState('');
  const [activitySearchTerm, setActivitySearchTerm] = useState('');

  const loadSummary = useCallback(async () => {
    try {
      const summaryData = await getUserSummary();
      setSummary(summaryData);
    } catch (loadError) {
      setError(loadError.message || 'Failed to load dashboard summary.');
    }
  }, []);

  const loadActivities = useCallback(async () => {
    setActivitiesLoading(true);

    try {
      const response = await getRecentUserActivities({ limit: 20 });
      setActivities(response.items.map(mapActivityToRow));
    } catch (loadError) {
      setError(loadError.message || 'Failed to load recent activities.');
    } finally {
      setActivitiesLoading(false);
    }
  }, []);

  useEffect(() => {
    setError('');
    loadSummary();
    loadActivities();
  }, [loadActivities, loadSummary]);

  const handleCreateUser = async (payload) => {
    setActionLoading(true);
    setError('');

    try {
      const created = await createUser(payload);
      setCreateOpen(false);
      showSuccess(`User created successfully${created?.id ? ` (ID: ${created.id})` : ''}.`);
      await Promise.all([loadSummary(), loadActivities()]);
    } catch (createError) {
      setError(createError.message || 'Failed to create user.');
      throw createError;
    } finally {
      setActionLoading(false);
    }
  };

  const filteredActivities = useMemo(() => {
    const normalizedSearch = activitySearchTerm.trim().toLowerCase();

    if (!normalizedSearch) {
      return activities;
    }

    return activities.filter((activity) =>
      [activity.summary, activity.entityType, activity.operation, activity.agentId, activity.timestamp]
        .filter(Boolean)
        .some((value) => String(value).toLowerCase().includes(normalizedSearch))
    );
  }, [activities, activitySearchTerm]);

  const columns = [
    {
      key: 'expand',
      header: '',
      className: 'w-8',
      render: () => <span className="text-base text-crm-textMuted">{'>'}</span>,
    },
    {
      key: 'timestamp',
      header: 'Timestamp',
      render: (row) => formatDateTime(row.timestamp),
    },
    {
      key: 'operation',
      header: 'Operation',
      render: (row) => <Badge label={row.operation} variant={operationBadgeVariant(row.operation)} />,
    },
    {
      key: 'entityType',
      header: 'Entity Type',
      render: (row) => <Badge label={row.entityType} />,
    },
    { key: 'summary', header: 'Summary' },
    { key: 'agentId', header: 'Agent ID' },
  ];

  return (
    <div className="space-y-6 p-4 sm:p-6">
      <Alert tone="danger" message={error} />

      <section className="space-y-4">
        <h1 className="text-3xl font-semibold text-crm-text">Admin Dashboard</h1>
        <div className="flex flex-wrap items-center gap-2">
          <Button className="rounded-full px-5" onClick={() => setCreateOpen(true)}>
            Create New User
          </Button>
          <Button variant="secondary" className="rounded-full px-5" onClick={() => navigate('/admin/users')}>
            User Management
          </Button>
          <Button
            variant="secondary"
            className="rounded-full px-5"
            onClick={() => navigate('/admin/transactions')}
          >
            View Transactions
          </Button>
        </div>
      </section>

      <CreateUserModal
        isOpen={createOpen}
        onClose={() => setCreateOpen(false)}
        onSubmit={handleCreateUser}
        loading={actionLoading}
      />

      <section className="space-y-4">
        <div className="flex items-center justify-between border-b border-crm-border pb-2">
          <h2 className="text-xl font-semibold text-crm-text">Recent User Activity Log</h2>
          <Badge label={`${summary.totalUsers} users`} variant="info" />
        </div>

        <div className="flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
          <form
            className="flex w-full flex-col gap-2 sm:max-w-[520px] sm:flex-row sm:items-end"
            onSubmit={(event) => {
              event.preventDefault();
              setActivitySearchTerm(activitySearchInput);
            }}
          >
            <Input
              id="admin-activity-search"
              placeholder="Search..."
              value={activitySearchInput}
              onChange={(event) => setActivitySearchInput(event.target.value)}
              containerClassName="w-full"
              className="rounded-full"
              aria-label="Search recent user activities"
            />
            <Button type="submit" variant="secondary" className="rounded-full">
              Search
            </Button>
          </form>

          <Button variant="secondary" size="sm" onClick={() => navigate('/admin/users')}>
            View
          </Button>
        </div>

        {activitiesLoading ? (
          <SkeletonRows rows={8} columns={6} />
        ) : (
          <Table columns={columns} rows={filteredActivities} emptyState="No recent user activities." />
        )}
      </section>
    </div>
  );
}

export default AdminDashboardPage;

