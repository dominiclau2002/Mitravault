import { useCallback, useEffect, useState } from 'react';
import Alert from '../components/feedback/Alert';
import Modal from '../components/common/Modal';
import UserListTable from '../features/users/UserListTable';
import CreateUserModal from '../features/users/CreateUserModal';
import EditUserModal from '../features/users/EditUserModal';
import DisableUserConfirmModal from '../features/users/DisableUserConfirmModal';
import ResetPasswordModal from '../features/users/ResetPasswordModal';
import useAuth from '../hooks/useAuth';
import {
  createUser,
  deleteUser,
  disableUser,
  enableUser,
  listUsers,
  resetPassword,
  updateUser,
} from '../services/userService';

function CredentialToast({ info, onDismiss }) {
  const [showPassword, setShowPassword] = useState(false);
  const [copied, setCopied] = useState(false);
  const [acknowledged, setAcknowledged] = useState(false);

  const handleCopy = async () => {
    try {
      if (info?.password) {
        await navigator.clipboard?.writeText(info.password);
        setCopied(true);
        setTimeout(() => setCopied(false), 2500);
      }
    } catch {
      setCopied(false);
    }
  };

  const handleAcknowledge = (checked) => {
    setAcknowledged(checked);
  };

  if (!info) return null;

  return (
    <div className="pointer-events-none fixed right-4 top-24 z-40 flex max-w-lg justify-end px-2 sm:right-8 sm:top-28 sm:px-0">
      <div className="pointer-events-auto flex w-full items-start gap-3 rounded-2xl border border-emerald-400/70 bg-gradient-to-br from-crm-bg to-emerald-500/10 p-5 shadow-[0_22px_55px_rgba(2,8,23,0.75)] backdrop-blur-md">
        <div className="mt-0.5 flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-emerald-500/15 text-emerald-400">
          <svg
            aria-hidden="true"
            viewBox="0 0 20 20"
            className="h-4 w-4"
            fill="none"
            xmlns="http://www.w3.org/2000/svg"
          >
            <circle cx="10" cy="10" r="9" stroke="currentColor" strokeWidth="1.6" />
            <path
              d="M6 10.5L8.5 13L14 7.5"
              stroke="currentColor"
              strokeWidth="1.8"
              strokeLinecap="round"
              strokeLinejoin="round"
            />
          </svg>
        </div>
        <div className="min-w-0 flex-1 text-sm">
          <div className="flex items-start justify-between gap-3">
            <div className="min-w-0">
              <p className="text-sm font-semibold text-crm-text">User created</p>
              <p className="mt-0.5 truncate text-xs text-crm-textMuted" title={info.email}>
                {info.email}
              </p>
            </div>
          </div>

          <div className="mt-3 space-y-1.5">
            <div className="flex flex-col gap-2">
              <div className="flex items-center justify-between gap-3">
                <div className="flex flex-col">
                  <span className="text-[11px] font-medium uppercase tracking-wide text-crm-textMuted">
                    Temporary password
                  </span>
                  <code className="mt-0.5 rounded-md bg-crm-surfaceAlt px-2 py-1 text-xs text-crm-text">
                    {showPassword ? info.password : '•'.repeat(Math.max(8, String(info.password || '').length))}
                  </code>
                </div>
                <div className="flex flex-col items-end gap-1">
                  <div className="flex items-center gap-2">
                    <button
                      type="button"
                      onClick={() => setShowPassword((previous) => !previous)}
                      className="text-xs font-medium text-crm-text underline-offset-2 hover:underline"
                    >
                      {showPassword ? 'Hide' : 'Show'}
                    </button>
                    <button
                      type="button"
                      onClick={handleCopy}
                      className="rounded-full border border-crm-border bg-crm-surface px-3 py-1 text-xs font-semibold text-crm-text shadow-sm transition-colors hover:bg-crm-surfaceAlt"
                    >
                      {copied ? 'Copied' : 'Copy'}
                    </button>
                  </div>
                </div>
              </div>

              <p className="text-[11px] text-crm-textMuted">
                This password expires on first login. Share it securely with the user.
              </p>

              <div className="mt-1 flex items-center justify-between gap-3">
                <label className="flex items-center gap-2 text-[11px] text-crm-textMuted">
                  <input
                    type="checkbox"
                    className="h-3.5 w-3.5 rounded border-crm-border text-crm-primary focus:ring-crm-primary/60"
                    checked={acknowledged}
                    onChange={(event) => handleAcknowledge(event.target.checked)}
                  />
                  <span>I’ve shared this password with the user.</span>
                </label>
                <button
                  type="button"
                  onClick={onDismiss}
                  disabled={!acknowledged}
                  className="rounded-full bg-crm-primary px-3 py-1 text-xs font-semibold text-white shadow-sm transition-colors hover:bg-crm-primary/90 disabled:cursor-not-allowed disabled:opacity-40"
                >
                  Ok
                </button>
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}

function AdminUsersPage() {
  const { user: currentUser, role: callerRole } = useAuth();
  const [users, setUsers] = useState([]);
  const [loading, setLoading] = useState(true);
  const [actionLoading, setActionLoading] = useState(false);
  const [error, setError] = useState('');
  const [createdTempInfo, setCreatedTempInfo] = useState(null);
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
      {createdTempInfo ? (
        <CredentialToast info={createdTempInfo} onDismiss={() => setCreatedTempInfo(null)} />
      ) : null}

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
            await refreshUsersOnly();
            setCreateOpen(false);
            if (created?.tempPassword) {
              setCreatedTempInfo({ email: created.email, password: created.tempPassword });
            }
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
