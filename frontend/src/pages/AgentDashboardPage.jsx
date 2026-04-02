import { useCallback, useEffect, useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import Button from '../components/common/Button';
import Input from '../components/common/Input';
import Alert from '../components/feedback/Alert';
import Pagination from '../components/common/Pagination';
import CreateClientModal from '../features/clients/CreateClientModal';
import AgentActivitiesTable from '../features/logs/AgentActivitiesTable';
import ActivityFilters from '../features/logs/ActivityFilters';
import useAuth from '../hooks/useAuth';
import useToast from '../hooks/useToast';
import { DEFAULT_PAGE_SIZE } from '../utils/constants';
import {
  createClient,
  getRecentAgentActivities,
} from '../services/clientService';

const baseFilters = {
  operations: [],
  agentId: '',
  dateFrom: '',
  timeFrom: '',
  dateTo: '',
  timeTo: '',
};

const toMillis = (value) => {
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? null : date.getTime();
};

const buildRange = ({ date, time }, { date: fallbackDate, time: fallbackTime }) => {
  const resolvedDate = date || fallbackDate || '';
  const resolvedTime = time || fallbackTime || '00:00';
  if (!resolvedDate) {
    return null;
  }
  return toMillis(`${resolvedDate}T${resolvedTime}`);
};

function AgentDashboardPage() {
  const { user } = useAuth();
  const { showSuccess } = useToast();
  const navigate = useNavigate();

  const [activities, setActivities] = useState([]);
  const [activitiesLoading, setActivitiesLoading] = useState(true);
  const [actionLoading, setActionLoading] = useState(false);
  const [error, setError] = useState('');

  const [createOpen, setCreateOpen] = useState(false);
  const [showFilters, setShowFilters] = useState(false);
  const [filters, setFilters] = useState(baseFilters);
  const [page, setPage] = useState(1);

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
      await loadActivities();
    } finally {
      setActionLoading(false);
    }
  };

  const filteredActivities = useMemo(() => {
    const selectedOperations = Array.isArray(filters.operations)
      ? filters.operations.map((op) => String(op).trim().toUpperCase()).filter(Boolean)
      : [];
    const normalizedAgentId = String(filters.agentId || '').trim().toLowerCase();

    const start = buildRange({ date: filters.dateFrom, time: filters.timeFrom }, { date: filters.dateFrom, time: '00:00' });
    const end = buildRange({ date: filters.dateTo, time: filters.timeTo }, { date: filters.dateTo, time: '23:59' });

    return activities.filter((activity) => {
      if (selectedOperations.length > 0 && !selectedOperations.includes(String(activity.operation || '').toUpperCase())) {
        return false;
      }

      if (normalizedAgentId) {
        const candidate = String(activity.agentId || '').toLowerCase();
        if (!candidate.includes(normalizedAgentId)) {
          return false;
        }
      }

      const ts = toMillis(activity.timestamp);
      if (start != null && (ts == null || ts < start)) {
        return false;
      }
      if (end != null && (ts == null || ts > end)) {
        return false;
      }

      return true;
    });
  }, [activities, filters]);

  const paginatedActivities = useMemo(() => {
    const pageSize = DEFAULT_PAGE_SIZE;
    const start = (page - 1) * pageSize;
    return filteredActivities.slice(start, start + pageSize);
  }, [filteredActivities, page]);

  const handleManageClients = () => navigate('/agent/clients');

  return (
    <div className="space-y-6 p-4 sm:p-6">
      <Alert tone="danger" message={error} />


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
          <Button variant="secondary" size="sm" onClick={() => setShowFilters((previous) => !previous)}>
            {showFilters ? 'Hide Filters' : 'Show Filters'}
          </Button>
        </div>

        {showFilters ? (
          <ActivityFilters
            filters={filters}
            onFilterChange={(field, value) => {
              setPage(1);
              setFilters((prev) => ({ ...prev, [field]: value }));
            }}
            onReset={() => {
              setPage(1);
              setFilters(baseFilters);
            }}
            pendingChanges={false}
            showAgentId
          />
        ) : null}

        <AgentActivitiesTable activities={paginatedActivities} loading={activitiesLoading} />
        <Pagination
          page={page}
          totalItems={filteredActivities.length}
          pageSize={DEFAULT_PAGE_SIZE}
          onPageChange={setPage}
        />
      </section>

    </div>
  );
}

export default AgentDashboardPage;
