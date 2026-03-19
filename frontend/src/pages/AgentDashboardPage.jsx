import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import Card from '../components/common/Card';
import Button from '../components/common/Button';
import Input from '../components/common/Input';
import Alert from '../components/feedback/Alert';
import CreateClientModal from '../features/clients/CreateClientModal';
import AgentActivitiesTable from '../features/logs/AgentActivitiesTable';
import useAuth from '../hooks/useAuth';
import useToast from '../hooks/useToast';
import {
  createClient,
  getClientSummary,
  getRecentAgentActivities,
} from '../services/clientService';

function AgentDashboardPage() {
  const { user } = useAuth();
  const { showSuccess } = useToast();
  const navigate = useNavigate();

  const [summary, setSummary] = useState({ totalClients: 0, pendingVerificationCount: 0 });
  const [activities, setActivities] = useState([]);
  const [activitiesLoading, setActivitiesLoading] = useState(true);
  const [actionLoading, setActionLoading] = useState(false);
  const [error, setError] = useState('');

  const [createOpen, setCreateOpen] = useState(false);
  const [activitySearchInput, setActivitySearchInput] = useState('');
  const [activitySearchTerm, setActivitySearchTerm] = useState('');

  const loadSummary = useCallback(async () => {
    setError('');

    try {
      const summaryData = await getClientSummary(user);
      setSummary(summaryData);
    } catch (loadError) {
      setError(loadError.message || 'Failed to load dashboard summary.');
    }
  }, [user]);

  useEffect(() => {
    loadSummary();
  }, [loadSummary]);

  const loadActivities = useCallback(async () => {
    setActivitiesLoading(true);

    try {
      const response = await getRecentAgentActivities({ viewer: user, limit: 20 });
      setActivities(response.items);
    } catch (loadError) {
      setError(loadError.message || 'Failed to load recent activities.');
    } finally {
      setActivitiesLoading(false);
    }
  }, [user]);

  useEffect(() => {
    loadActivities();
  }, [loadActivities]);

  const handleCreateClient = async (payload) => {
    setActionLoading(true);

    try {
      const created = await createClient(payload, user);
      setCreateOpen(false);
      setError('');
      showSuccess(`Client created successfully${created?.id ? ` (ID: ${created.id})` : ''}.`);
      await Promise.all([loadSummary(), loadActivities()]);
    } catch (createError) {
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
      [
        activity.summary,
        activity.entityType,
        activity.operation,
        activity.agentId,
        activity.details?.action,
      ]
        .filter(Boolean)
        .some((value) => String(value).toLowerCase().includes(normalizedSearch))
    );
  }, [activities, activitySearchTerm]);

  const handleManageClients = () => navigate('/agent/clients');

  const handleViewActivities = () => {
    // TODO(agent-ui): Replace with dedicated activities page route when available.
    navigate('/transactions');
  };

  return (
    <div className="space-y-6 p-4 sm:p-6">
      <Alert tone="danger" message={error} />

      <div className="flex items-center">
        <Link to="/agent" className="text-xs font-medium uppercase tracking-[0.18em] text-crm-textMuted">
          Home
        </Link>
      </div>

      <section className="space-y-4">
        <h1 className="text-3xl font-semibold text-crm-text">Agent Dashboard</h1>
        <div className="flex flex-wrap items-center gap-2">
          <Button className="rounded-full px-5" onClick={() => setCreateOpen(true)}>
            Create New Client
          </Button>
          <Button variant="secondary" className="rounded-full px-5" onClick={handleManageClients}>
            Manage Clients
          </Button>
          <Button variant="secondary" className="rounded-full px-5" onClick={() => navigate('/transactions')}>
            View Transactions
          </Button>
        </div>
      </section>

      <CreateClientModal
        isOpen={createOpen}
        onClose={() => setCreateOpen(false)}
        onSubmit={handleCreateClient}
        loading={actionLoading}
      />

      <section className="space-y-4">
        <h2 className="border-b border-crm-border pb-2 text-xl font-semibold text-crm-text">Recent Activities</h2>

        <div className="flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
          <form
            className="flex w-full flex-col gap-2 sm:max-w-[520px] sm:flex-row sm:items-end"
            onSubmit={(event) => {
              event.preventDefault();
              setActivitySearchTerm(activitySearchInput);
            }}
          >
            <Input
              id="recent-activity-search"
              placeholder="Search..."
              value={activitySearchInput}
              onChange={(event) => setActivitySearchInput(event.target.value)}
              containerClassName="w-full"
              aria-label="Search recent activities"
            />
            <Button type="submit">Search</Button>
          </form>

          <Button variant="secondary" size="sm" onClick={handleViewActivities}>
            View
          </Button>
        </div>

        <AgentActivitiesTable activities={filteredActivities} loading={activitiesLoading} />
      </section>

    </div>
  );
}

export default AgentDashboardPage;
