import { useCallback, useEffect, useState } from 'react';
import PageShell from '../components/layout/PageShell';
import Card from '../components/common/Card';
import Badge from '../components/common/Badge';
import Alert from '../components/feedback/Alert';
import UserListTable from '../features/users/UserListTable';
import CreateUserModal from '../features/users/CreateUserModal';
import EditUserModal from '../features/users/EditUserModal';
import DisableUserConfirmModal from '../features/users/DisableUserConfirmModal';
import ResetPasswordModal from '../features/users/ResetPasswordModal';
import {
  createUser,
  disableUser,
  enableUser,
  listUsers,
  resetPassword,
  updateUser,
} from '../services/userService';

const initialFilters = {
  search: '',
  status: 'all',
  role: 'all',
};

function AdminUsersPage() {
  const [users, setUsers] = useState([]);
  const [filters, setFilters] = useState(initialFilters);
  const [loading, setLoading] = useState(true);
  const [actionLoading, setActionLoading] = useState(false);
  const [error, setError] = useState('');
  const [createOpen, setCreateOpen] = useState(false);
  const [editingUser, setEditingUser] = useState(null);
  const [disableUserTarget, setDisableUserTarget] = useState(null);
  const [resetPasswordTarget, setResetPasswordTarget] = useState(null);

  const fetchUsers = useCallback(async () => {
    const response = await listUsers(filters);
    setUsers(response.items);
  }, [filters]);

  const loadPage = useCallback(async () => {
    setLoading(true);
    setError('');

    try {
      await fetchUsers();
    } catch (loadError) {
      setError(loadError.message || 'Failed to load users.');
    } finally {
      setLoading(false);
    }
  }, [fetchUsers]);

  useEffect(() => {
    loadPage();
  }, [loadPage]);

  const refreshUsersOnly = async () => {
    try {
      await fetchUsers();
    } catch (refreshError) {
      setError(refreshError.message || 'Failed to refresh users.');
    }
  };

  const runUserAction = async (handler, onSuccess) => {
    setActionLoading(true);
    setError('');

    try {
      const result = await handler();
      await refreshUsersOnly();
      onSuccess?.(result);
      return result;
    } catch (actionError) {
      setError(actionError.message || 'Action failed.');
      return null;
    } finally {
      setActionLoading(false);
    }
  };

  return (
    <PageShell title="User Management" subtitle="Create, update, disable users, and reset credentials.">
      <Alert tone="danger" message={error} />

      <Card
        title="Manage Accounts"
        subtitle="Search, filter, and administer platform users."
        actions={<Badge label={loading ? 'Loading' : `${users.length} records`} variant="info" />}
      >
        <UserListTable
          users={users}
          loading={loading}
          actionLoading={actionLoading}
          filters={filters}
          onFilterChange={(field, value) => {
            setFilters((prev) => ({ ...prev, [field]: value }));
          }}
          onCreateUser={() => setCreateOpen(true)}
          onEdit={(user) => setEditingUser(user)}
          onDisable={(user) => setDisableUserTarget(user)}
          onEnable={(user) => runUserAction(() => enableUser(user.id))}
          onResetPassword={(user) => setResetPasswordTarget(user)}
        />
      </Card>

      <CreateUserModal
        isOpen={createOpen}
        onClose={() => setCreateOpen(false)}
        loading={actionLoading}
        onSubmit={async (payload) => {
          await runUserAction(() => createUser(payload), () => setCreateOpen(false));
        }}
      />

      <EditUserModal
        isOpen={Boolean(editingUser)}
        user={editingUser}
        loading={actionLoading}
        onClose={() => setEditingUser(null)}
        onSubmit={async (payload) => {
          await runUserAction(() => updateUser(editingUser.id, payload), () => setEditingUser(null));
        }}
      />

      <DisableUserConfirmModal
        isOpen={Boolean(disableUserTarget)}
        user={disableUserTarget}
        loading={actionLoading}
        onClose={() => setDisableUserTarget(null)}
        onConfirm={async () => {
          await runUserAction(() => disableUser(disableUserTarget.id), () => setDisableUserTarget(null));
        }}
      />

      <ResetPasswordModal
        isOpen={Boolean(resetPasswordTarget)}
        user={resetPasswordTarget}
        loading={actionLoading}
        onClose={() => {
          setResetPasswordTarget(null);
          refreshUsersOnly();
        }}
        onConfirm={(newPassword) => runUserAction(() => resetPassword(resetPasswordTarget.id, newPassword))}
      />
    </PageShell>
  );
}

export default AdminUsersPage;
