import { useCallback, useEffect, useState } from 'react';
import PageShell from '../components/layout/PageShell';
import Card from '../components/common/Card';
import Badge from '../components/common/Badge';
import Alert from '../components/feedback/Alert';
import { formatDateTime } from '../utils/formatters';
import { getRecentUserActivities, getUserSummary } from '../services/userService';

function AdminDashboardPage() {
  const [summary, setSummary] = useState({ totalUsers: 0, activeAgents: 0, disabledUsers: 0 });
  const [activities, setActivities] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const loadDashboard = useCallback(async () => {
    setLoading(true);
    setError('');

    try {
      const [summaryData, activityData] = await Promise.all([
        getUserSummary(),
        getRecentUserActivities({ limit: 6 }),
      ]);

      setSummary(summaryData);
      setActivities(activityData.items);
    } catch (loadError) {
      setError(loadError.message || 'Failed to load dashboard data.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadDashboard();
  }, [loadDashboard]);

  return (
    <PageShell title="Admin Dashboard" subtitle="Manage platform users, account states, and credentials.">
      <Alert tone="danger" message={error} />

      <section className="grid gap-4 sm:grid-cols-3">
        <Card title="Total Users">
          <p className="text-2xl font-semibold text-crm-text">{summary.totalUsers}</p>
        </Card>
        <Card title="Active Agents">
          <p className="text-2xl font-semibold text-crm-text">{summary.activeAgents}</p>
        </Card>
        <Card title="Disabled Users">
          <p className="text-2xl font-semibold text-crm-text">{summary.disabledUsers}</p>
        </Card>
      </section>

      <Card
        title="Recent Activities"
        subtitle="Latest admin-side account activity."
        actions={<Badge label={loading ? 'Loading' : `${activities.length} items`} variant="info" />}
      >
        {loading ? (
          <p className="text-sm text-crm-textMuted">Loading recent activities...</p>
        ) : activities.length ? (
          <ul className="space-y-3">
            {activities.map((activity) => (
              <li key={activity.id} className="border-b border-crm-border pb-3 last:border-b-0 last:pb-0">
                <p className="text-sm text-crm-text">{activity.message}</p>
                <p className="mt-1 text-xs text-crm-textMuted">{formatDateTime(activity.timestamp)}</p>
              </li>
            ))}
          </ul>
        ) : (
          <p className="text-sm text-crm-textMuted">
            No recent activities yet. Activity events will appear here when backend audit logs are connected.
          </p>
        )}
      </Card>
    </PageShell>
  );
}

export default AdminDashboardPage;
