import { useCallback, useEffect, useState } from 'react';
import Alert from '../components/feedback/Alert';
import Modal from '../components/common/Modal';
import UserListTable from '../features/users/UserListTable';
import CreateUserModal from '../features/users/CreateUserModal';
import EditUserModal from '../features/users/EditUserModal';
import DisableUserConfirmModal from '../features/users/DisableUserConfirmModal';
import ResetPasswordModal from '../features/users/ResetPasswordModal';
import useAuth from '../hooks/useAuth';
import useToast from '../hooks/useToast';
import {
  createUser,
  deleteUser,
  disableUser,
  enableUser,
  listUsers,
  resetPassword,
  updateUser,
} from '../services/userService';

function AdminUsersPage() {
  const { user: currentUser, role: callerRole } = useAuth();
  const { showSuccess } = useToast();
  const [users, setUsers] = useState([]);
  const [loading, setLoading] = useState(true);
  const [actionLoading, setActionLoading] = useState(false);
  const [error, setError] = useState('');
  const [createOpen, setCreateOpen] = useState(false);
  const [editingUser, setEditingUser] = useState(null);
  const [disableUserTarget, setDisableUserTarget] = useState(null);
  const [deleteUserTarget, setDeleteUserTarget] = useState(null);
  const [resetPasswordTarget, setResetPasswordTarget] = useState(null);

  const fetchUsers = useCallback(async () => {
    const response = await listUsers();
    setUsers(response.items.filter((u) => u.id !== currentUser?.id));
  }, [currentUser?.id]);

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
    <div className="space-y-4 p-4">
      <Alert tone="danger" message={error} />

      <section className="min-h-[calc(100vh-112px)] overflow-hidden">
        <header className="border-b border-crm-border px-4 py-4 sm:px-5">
          <h1 className="text-3xl font-semibold text-crm-text">User Management</h1>
        </header>

        <div className="space-y-6 p-4 sm:p-5">
          <UserListTable
            users={users}
            loading={loading}
            actionLoading={actionLoading}
            currentUserId={currentUser?.id}
            onCreateUser={() => setCreateOpen(true)}
            onEdit={(user) => setEditingUser(user)}
            onDisable={(user) => setDisableUserTarget(user)}
            onEnable={(user) => runUserAction(() => enableUser(user.id))}
            onDelete={(user) => setDeleteUserTarget(user)}
            onResetPassword={(user) => setResetPasswordTarget(user)}
          />
        </div>
      </section>

      <CreateUserModal
        isOpen={createOpen}
        onClose={() => setCreateOpen(false)}
        loading={actionLoading}
        onSubmit={async (payload) => {
          setActionLoading(true);
          try {
            const created = await createUser(payload);
            setCreateOpen(false);
            setError('');
            showSuccess(`User created. Cognito invite email sent to ${created.email}.`);
            await refreshUsersOnly();
          } finally {
            setActionLoading(false);
          }
        }}
      />

      <EditUserModal
        isOpen={Boolean(editingUser)}
        user={editingUser}
        loading={actionLoading}
        onClose={() => setEditingUser(null)}
        onSubmit={async (payload) => {
          await runUserAction(
            () => updateUser(editingUser.id, payload, callerRole),
            () => setEditingUser(null)
          );
        }}
      />

      <DisableUserConfirmModal
        isOpen={Boolean(disableUserTarget)}
        user={disableUserTarget}
        loading={actionLoading}
        onClose={() => setDisableUserTarget(null)}
        onConfirm={async () => {
          await runUserAction(
            () => disableUser(disableUserTarget.id),
            () => setDisableUserTarget(null)
          );
        }}
      />

      <Modal
        isOpen={Boolean(deleteUserTarget)}
        title="Delete User"
        description={`Permanently delete ${deleteUserTarget?.email}? This cannot be undone.`}
        confirmLabel="Delete"
        confirmVariant="danger"
        isLoading={actionLoading}
        onCancel={() => setDeleteUserTarget(null)}
        onConfirm={async () => {
          await runUserAction(
            () => deleteUser(deleteUserTarget.id),
            () => setDeleteUserTarget(null)
          );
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
        onConfirm={(newPassword) =>
          runUserAction(() => resetPassword(resetPasswordTarget.id, newPassword))
        }
      />
    </div>
  );
}

export default AdminUsersPage;
