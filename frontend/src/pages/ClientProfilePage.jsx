import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import PageShell from '../components/layout/PageShell';
import Button from '../components/common/Button';
import Card from '../components/common/Card';
import Alert from '../components/feedback/Alert';
import Spinner from '../components/feedback/Spinner';
import ClientProfileView from '../features/clients/ClientProfileView';
import DeleteClientConfirm from '../features/clients/DeleteClientConfirm';
import GdprDeleteConfirm from '../features/clients/GdprDeleteConfirm';
import AccountList from '../features/accounts/AccountList';
import CreateAccountModal from '../features/accounts/CreateAccountModal';
import DeleteAccountConfirm from '../features/accounts/DeleteAccountConfirm';
import ActivityLogList from '../features/logs/ActivityLogList';
import useAuth from '../hooks/useAuth';
import useToast from '../hooks/useToast';
import {
  deleteClient,
  exportClientData,
  gdprDeleteClient,
  getClientActivity,
  getClientById,
  sendClientVerificationEmail,
  updateClient,
  verifyClient,
} from '../services/clientService';
import { createAccount, deleteAccount, listAccountsByClient } from '../services/accountService';
import { DASHBOARD_PATHS, ROLES } from '../config/roles';
import { USE_REAL_CLIENT_API } from '../config/env';

const tabs = [
  { key: 'profile', label: 'Details' },
  { key: 'accounts', label: 'Accounts' },
  { key: 'logs', label: 'Audit Log' },
];

function ClientProfilePage() {
  const { clientId } = useParams();
  const navigate = useNavigate();
  const { user, role } = useAuth();
  const { showSuccess } = useToast();

  const [activeTab, setActiveTab] = useState('profile');
  const [client, setClient] = useState(null);
  const [accounts, setAccounts] = useState([]);
  const [logs, setLogs] = useState([]);
  const [loading, setLoading] = useState(true);
  const [accountsLoading, setAccountsLoading] = useState(false);
  const [actionLoading, setActionLoading] = useState(false);
  const [error, setError] = useState('');
  const [showDeleteClient, setShowDeleteClient] = useState(false);
  const [showGdprDelete, setShowGdprDelete] = useState(false);
  const [exportLoading, setExportLoading] = useState(false);
  const [accountToDelete, setAccountToDelete] = useState(null);
  const [showCreateAccount, setShowCreateAccount] = useState(false);

  const loadClient = useCallback(async () => {
    setLoading(true);
    setError('');

    try {
      const clientData = await getClientById(clientId, user);
      setClient(clientData);
    } catch (loadError) {
      setError(loadError.message || 'Failed to load client profile.');
    } finally {
      setLoading(false);
    }
  }, [clientId, user]);

  const loadAccounts = useCallback(async () => {
    setAccountsLoading(true);
    setError('');

    try {
      const accountsData = await listAccountsByClient(clientId, user);
      setAccounts(accountsData.items || []);
    } catch (loadError) {
      setError(loadError.message || 'Failed to load client accounts.');
    } finally {
      setAccountsLoading(false);
    }
  }, [clientId, user]);

  const loadLogs = useCallback(async () => {
    if (USE_REAL_CLIENT_API) {
      setLogs([]);
      return;
    }

    setError('');

    try {
      const logData = await getClientActivity(clientId, user);
      setLogs(logData);
    } catch (loadError) {
      setError(loadError.message || 'Failed to load client activity logs.');
    }
  }, [clientId, user]);

  useEffect(() => {
    loadClient();
  }, [loadClient]);

  useEffect(() => {
    if (activeTab === 'accounts' && client?.id) {
      loadAccounts();
    }
  }, [activeTab, client?.id, loadAccounts]);

  useEffect(() => {
    if (activeTab === 'logs' && client?.id && !USE_REAL_CLIENT_API) {
      loadLogs();
    }
  }, [activeTab, client?.id, loadLogs]);

  const runAction = async (handler, { reloadClient = false, reloadAccounts = false, reloadLogs = false } = {}) => {
    setActionLoading(true);
    setError('');

    try {
      const result = await handler();
      const refreshTasks = [];

      if (reloadClient) {
        refreshTasks.push(loadClient());
      }

      if (reloadAccounts) {
        refreshTasks.push(loadAccounts());
      }

      if (reloadLogs && !USE_REAL_CLIENT_API) {
        refreshTasks.push(loadLogs());
      }

      if (refreshTasks.length > 0) {
        await Promise.all(refreshTasks);
      }

      return result;
    } catch (actionError) {
      setError(actionError.message || 'Action failed.');
      throw actionError;
    } finally {
      setActionLoading(false);
    }
  };

  if (loading) {
    return (
      <div className="flex min-h-[calc(100vh-56px)] items-center justify-center">
        <Spinner />
      </div>
    );
  }

  if (!client) {
    return (
      <PageShell title="Client Profile" subtitle="Client record was not found.">
        <Alert tone="danger" message={error || 'Client not found.'} />
      </PageShell>
    );
  }

  return (
    <PageShell
      title={client.fullName}
      subtitle={`Client ID: ${client.id}`}
      actions={
        <div className="flex flex-wrap items-center gap-2">
          {role === ROLES.AGENT && (
            <Button
              variant="secondary"
              className="h-10 shrink-0 rounded-full px-5"
              disabled={exportLoading}
              onClick={async () => {
                setExportLoading(true);
                try {
                  await exportClientData(client.id);
                } catch {
                  setError('Failed to export client data.');
                } finally {
                  setExportLoading(false);
                }
              }}
            >
              {exportLoading ? 'Exporting…' : 'Download Data Export'}
            </Button>
          )}
          <Button
            variant="secondary"
            className="h-10 shrink-0 rounded-full px-5"
            onClick={() => setShowDeleteClient(true)}
          >
            Delete Client
          </Button>
          {role === ROLES.AGENT && (
            <Button
              variant="danger"
              className="h-10 shrink-0 rounded-full px-5"
              onClick={() => setShowGdprDelete(true)}
            >
              GDPR Erase
            </Button>
          )}
        </div>
      }
    >
      <Alert tone="danger" message={error} />

      <div className="inline-flex w-fit flex-wrap items-center gap-1 rounded-xl border border-crm-border bg-crm-surfaceAlt/80 p-1">
        {tabs.map((tab) => (
          <button
            key={tab.key}
            type="button"
            className={`rounded-lg px-3 py-1.5 text-sm font-semibold transition-colors ${
              activeTab === tab.key
                ? 'bg-crm-bg text-crm-text'
                : 'text-crm-textMuted hover:text-crm-text'
            }`}
            onClick={() => setActiveTab(tab.key)}
          >
            {tab.label}
          </button>
        ))}
      </div>

      {activeTab === 'profile' ? (
        <div className="space-y-4">
          <ClientProfileView
            client={client}
            loading={actionLoading}
            onSave={(payload) =>
              runAction(() => updateClient(client.id, payload, user), {
                reloadClient: true,
                reloadLogs: true,
              })
            }
            onVerify={(payload) =>
              runAction(() => verifyClient(client.id, payload, user), {
                reloadClient: true,
                reloadLogs: true,
              }).then(() => {
                if (String(payload?.verificationStatus || '').toUpperCase() === 'VERIFIED') {
                  showSuccess('Client verified successfully.');
                }
              })
            }
            onSendVerificationEmail={async () => {
              const updatedClient = await runAction(
                () => sendClientVerificationEmail(client.id, user),
                { reloadLogs: true }
              );

              if (updatedClient) {
                setClient(updatedClient);
              }
            }}
          />
        </div>
      ) : null}

      {activeTab === 'accounts' ? (
        <AccountList
          accounts={accounts}
          loading={accountsLoading}
          actionLoading={actionLoading}
          onCreateAccount={() => setShowCreateAccount(true)}
          onDeleteAccount={(account) => setAccountToDelete(account)}
        />
      ) : null}

      {!USE_REAL_CLIENT_API && activeTab === 'logs' ? (
        <Card title="Audit Log" subtitle="Audit trail for profile and account actions.">
          <ActivityLogList logs={logs} />
        </Card>
      ) : null}

      {USE_REAL_CLIENT_API && activeTab === 'logs' ? (
        <Card title="Audit Log" subtitle="Audit trail data is currently available in mock mode only.">
          <p className="text-sm text-crm-textMuted">
            Set `VITE_USE_MOCK=true` in `frontend/.env` to view demo activity logs from this page.
          </p>
        </Card>
      ) : null}

      <CreateAccountModal
        isOpen={showCreateAccount}
        loading={actionLoading}
        onClose={() => setShowCreateAccount(false)}
        onSubmit={async (payload) => {
          const created = await runAction(() => createAccount({ ...payload, clientId: client.id }, user), {
            reloadAccounts: true,
            reloadLogs: true,
          });
          setShowCreateAccount(false);
          showSuccess(`Account created successfully${created?.id ? ` (ID: ${created.id})` : ''}.`);
        }}
      />

      <GdprDeleteConfirm
        isOpen={showGdprDelete}
        clientName={client.fullName}
        loading={actionLoading}
        onClose={() => setShowGdprDelete(false)}
        onConfirm={async () => {
          const deletedClientId = client.id;
          await runAction(() => gdprDeleteClient(client.id, user));
          setShowGdprDelete(false);
          showSuccess(`All data for client ${deletedClientId} has been permanently erased.`);
          navigate(DASHBOARD_PATHS[role] || '/login');
        }}
      />

      <DeleteClientConfirm
        isOpen={showDeleteClient}
        clientName={client.fullName}
        loading={actionLoading}
        onClose={() => setShowDeleteClient(false)}
        onConfirm={async () => {
          const deletedClientId = client.id;
          await runAction(() => deleteClient(client.id, user));
          setShowDeleteClient(false);
          showSuccess(`Client deleted successfully${deletedClientId ? ` (ID: ${deletedClientId})` : ''}.`);
          navigate(DASHBOARD_PATHS[role] || '/login');
        }}
      />

      <DeleteAccountConfirm
        isOpen={Boolean(accountToDelete)}
        accountId={accountToDelete?.id}
        onClose={() => setAccountToDelete(null)}
        onConfirm={async () => {
          if (!accountToDelete) {
            return;
          }

          const deletedAccountId = accountToDelete.id;

          await runAction(() => deleteAccount(deletedAccountId, user), {
            reloadAccounts: true,
            reloadLogs: true,
          });
          setAccountToDelete(null);
          showSuccess(`Account deleted successfully${deletedAccountId ? ` (ID: ${deletedAccountId})` : ''}.`);
        }}
        loading={actionLoading}
      />
    </PageShell>
  );
}

export default ClientProfilePage;
