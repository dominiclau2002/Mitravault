import { useCallback, useEffect, useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import Alert from '../components/feedback/Alert';
import Button from '../components/common/Button';
import Input from '../components/common/Input';
import Pagination from '../components/common/Pagination';
import AgentActivitiesTable from '../features/logs/AgentActivitiesTable';
import ActivityFilters from '../features/logs/ActivityFilters';
import CreateUserModal from '../features/users/CreateUserModal';
import useToast from '../hooks/useToast';
import { DEFAULT_PAGE_SIZE } from '../utils/constants';
import { createUser, getRecentUserActivities, getUserSummary } from '../services/userService';

const baseFilters = {
  operations: [],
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

function AdminDashboardPage() {
  const navigate = useNavigate();
  const { showSuccess } = useToast();

  const [summary, setSummary] = useState({ totalUsers: 0 });
  const [activities, setActivities] = useState([]);
  const [activitiesLoading, setActivitiesLoading] = useState(true);
  const [actionLoading, setActionLoading] = useState(false);
  const [error, setError] = useState('');
  const [createOpen, setCreateOpen] = useState(false);
  const [showFilters, setShowFilters] = useState(false);
  const [filters, setFilters] = useState(baseFilters);
  const [page, setPage] = useState(1);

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
      setActivities(response.items);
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
    const selectedOperations = Array.isArray(filters.operations)
      ? filters.operations.map((op) => String(op).trim().toUpperCase()).filter(Boolean)
      : [];

    const start = buildRange({ date: filters.dateFrom, time: filters.timeFrom }, { date: filters.dateFrom, time: '00:00' });
    const end = buildRange({ date: filters.dateTo, time: filters.timeTo }, { date: filters.dateTo, time: '23:59' });

    return activities.filter((activity) => {
      if (selectedOperations.length > 0 && !selectedOperations.includes(String(activity.operation || '').toUpperCase())) {
        return false;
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
          <h2 className="text-xl font-semibold text-crm-text">Recent Activities</h2>
        </div>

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

export default AdminDashboardPage;

